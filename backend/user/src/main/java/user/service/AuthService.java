package user.service;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import com.auction.entities.database.User;
import com.auction.entities.msg.EventType;
import com.auction.entities.msg.RabbitMessage;
import com.auction.rabbitmq.config.RabbitTopology;
import com.auction.rabbitmq.services.ReactiveRabbitProducer;
import com.auction.redis.service.ReactiveRedisService;
import com.auction.utils.JwtUtils;
import com.auction.utils.TimeUtils;
import com.auction.constants.ServiceConstants;
import com.auction.utils.ServiceExceptionUtils;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import user.mfa.MfaService;
import user.repository.UserRepository;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int OTP_BOUND = 1_000_000;
    private static final int MAX_OTP_ATTEMPTS = 5;
    private static final int MAX_OTP_SENDS_PER_HOUR = 5;
    private static final Duration OTP_TTL = Duration.ofMinutes(ServiceConstants.OTP_EXPIRY_MINUTES);

    private final UserRepository userRepository;
    private final BCryptPasswordEncoder passwordEncoder;
    private final ReactiveRedisService redisClient;
    private final JwtUtils jwtUtils;
    private final RefreshTokenService refreshTokens;
    private final MfaService mfa;
    private final ReactiveRabbitProducer rabbitProducer;
    private final String unknownUserHash;

    public AuthService(
            UserRepository userRepository,
            BCryptPasswordEncoder passwordEncoder,
            ReactiveRedisService redisClient,
            JwtUtils jwtUtils,
            RefreshTokenService refreshTokens,
            MfaService mfa,
            ReactiveRabbitProducer rabbitProducer
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.redisClient = redisClient;
        this.jwtUtils = jwtUtils;
        this.refreshTokens = refreshTokens;
        this.mfa = mfa;
        this.rabbitProducer = rabbitProducer;
        this.unknownUserHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    /**
     * Register new user
     */
    public Mono<RegisterResult> register(String email, String password, String fullName, String phone, String address) {
        log.info("User registration initiated for email: {}", email);

        return userRepository.existsByEmail(email)
                .flatMap(exists -> {
                    if (exists) {
                        log.warn("Registration failed - email already exists: {}", email);
                        return ServiceExceptionUtils.emailAlreadyExists();
                    }

                    User user = new User();
                    user.setEmail(email);
                    user.setPasswordHash(passwordEncoder.encode(password));
                    user.setFullName(fullName);
                    user.setPhone(phone);
                    user.setAddress(address);
                    user.setRole(ServiceConstants.ROLE_BIDDER);
                    user.setIsEmailVerified(false);
                    user.setPositiveReviews(0);
                    user.setNegativeReviews(0);
                    user.setCreatedAt(TimeUtils.now());

                    return userRepository.save(user)
                            .flatMap(savedUser -> {
                                String otp = generateOTP();

                                return storeOTP(otpKey(ServiceConstants.REDIS_KEY_OTP_PREFIX, savedUser.getEmail()), otp)
                                        .then(sendOTPEmail(savedUser, otp))
                                        .then(Mono.just(new RegisterResult(
                                                savedUser.getId(),
                                                savedUser.getEmail(),
                                                ServiceConstants.SUCCESS_REGISTRATION
                                        )))
                                        .doOnSuccess(v -> log.info("User registered successfully: email={}, userId={}", email, savedUser.getId()))
                                        .doOnError(e -> log.error("Error during registration for email={}: {}", email, e.getMessage(), e));
                            });
                })
                .doOnError(e -> log.error("Unexpected error during registration for email={}: {}", email, e.getMessage(), e));
    }

    /**
     * Generate 6-digit OTP
     */
    private String generateOTP() {
        return String.format("%06d", RANDOM.nextInt(OTP_BOUND));
    }

    /** One key per mailbox however the address is typed, so changing case does not buy extra attempts. */
    private static String otpKey(String prefix, String email) {
        return prefix + email.trim().toLowerCase(Locale.ROOT);
    }

    /** Store a new code and give it a fresh set of attempts. */
    private Mono<Void> storeOTP(String key, String otp) {
        return redisClient.set(key, otp, OTP_TTL)
                .then(redisClient.delete(key + ":attempts"))
                .then();
    }

    /**
     * Check a code. Each check uses up an attempt before comparing, so parallel
     * guesses cannot get past the limit.
     */
    private Mono<Void> checkOTP(String key, String otp) {
        String attemptsKey = key + ":attempts";
        return redisClient.get(key)
                .switchIfEmpty(ServiceExceptionUtils.otpExpired())
                .flatMap(cachedOtp -> redisClient.hIncrement(attemptsKey, "count", 1)
                        .flatMap(attempts -> redisClient.expire(attemptsKey, OTP_TTL).thenReturn(attempts))
                        .flatMap(attempts -> {
                            if (attempts > MAX_OTP_ATTEMPTS) {
                                return redisClient.delete(key).then(ServiceExceptionUtils.<Void>otpExpired());
                            }
                            return cachedOtp.equals(otp) ? Mono.<Void>empty() : ServiceExceptionUtils.<Void>invalidOTP();
                        }));
    }

    /**
     * Limit how many codes one address can request per hour. Counted before the
     * account lookup, so the answer does not reveal whether the account exists.
     */
    private Mono<Void> limitOTPSends(String key) {
        String sendsKey = key + ":sends:" + System.currentTimeMillis() / Duration.ofHours(1).toMillis();
        return redisClient.hIncrement(sendsKey, "count", 1)
                .flatMap(sends -> redisClient.expire(sendsKey, Duration.ofHours(1)).thenReturn(sends))
                .flatMap(sends -> sends > MAX_OTP_SENDS_PER_HOUR
                        ? ServiceExceptionUtils.<Void>customError(ServiceConstants.ERROR_TOO_MANY_OTP_REQUESTS)
                        : Mono.<Void>empty());
    }
    
    /**
     * Send OTP email via RabbitMQ (fire and forget)
     */
    private Mono<Void> sendOTPEmail(User user, String otp) {
        String email = user.getEmail();
        Integer userId = user.getId();
        Map<String, String> emailPayload = new HashMap<>();
        emailPayload.put("email", email);
        emailPayload.put("userName", user.getFullName() != null ? user.getFullName() : email);
        emailPayload.put("otp", otp);
        emailPayload.put("expiryMinutes", String.valueOf(ServiceConstants.OTP_EXPIRY_MINUTES));

        RabbitMessage message = RabbitMessage.builder()
                .eventId(UUID.randomUUID().toString())
                .eventType(EventType.TASK_SEND_MAIL_OTP)
                .timestamp(System.currentTimeMillis())
                .userId(String.valueOf(userId))
                .payload(emailPayload)
                .build();

        return rabbitProducer.publish(RabbitTopology.mailKey(message.getEventType()), message.getEventId(), message)
                .doOnSuccess(v -> log.info("OTP email sent successfully to queue for userId={}, email={}", userId, email))
                .doOnError(e -> log.error("Failed to send OTP email to queue for userId={}, email={}, error={}", userId, email, e.getMessage(), e))
                .onErrorResume(e -> Mono.empty()); // Fire and forget
    }

    /**
     * Login user
     * @param mfaCode empty unless the answer to a first try was mfaRequired
     */
    public Mono<LoginResult> login(String email, String password, String mfaCode) {
        log.info("Login attempt for email: {}", email);

        return userRepository.findByEmail(email)
                .switchIfEmpty(Mono.defer(() -> {
                    log.warn("Login failed - user not found for email: {}", email);
                    // As slow as a wrong password, or the time would tell which addresses have an account
                    return passwordMatches(password, unknownUserHash)
                            .then(ServiceExceptionUtils.invalidCredentials());
                }))
                .flatMap(user -> passwordMatches(password, user.getPasswordHash()).flatMap(matches -> {
                    if (!matches) {
                        log.warn("Login failed - invalid password for email: {}", email);
                        return ServiceExceptionUtils.invalidCredentials();
                    }

                    // Check if email is verified
                    if (!Boolean.TRUE.equals(user.getIsEmailVerified())) {
                        log.warn("Login failed - email not verified for userId: {}", user.getId());
                        return ServiceExceptionUtils.emailNotVerified();
                    }

                    return finishLogin(user, mfaCode);
                }))
                .doOnError(e -> log.error("Error during login for email={}: {}", email, e.getMessage(), e));
    }

    /** BCrypt is slow on purpose. On the thread that serves the database it would hold up everybody else. */
    private Mono<Boolean> passwordMatches(String password, String hash) {
        return Mono.fromCallable(() -> passwordEncoder.matches(password, hash))
                .subscribeOn(Schedulers.boundedElastic());
    }

    /** The user has proved who they are; accounts with two-step login need a code too. */
    private Mono<LoginResult> finishLogin(User user, String mfaCode) {
        return mfa.isEnabled(user.getId())
                .flatMap(enabled -> {
                    if (!enabled) {
                        return startSession(user, false);
                    }
                    if (mfaCode.isBlank()) {
                        return Mono.just(LoginResult.MFA_REQUIRED);
                    }
                    return mfa.check(user.getId(), mfaCode).then(Mono.defer(() -> startSession(user, true)));
                });
    }

    private Mono<LoginResult> startSession(User user, boolean usedMfa) {
        log.info("Login successful for userId: {}, two steps: {}", user.getId(), usedMfa);
        return refreshTokens.start(user.getId(), usedMfa)
                .map(refreshToken -> new LoginResult(
                        jwtUtils.generateAccessToken(user.getId(), user.getEmail(), user.getRole(), usedMfa),
                        refreshToken,
                        user.getId(),
                        user.getEmail(),
                        user.getFullName(),
                        user.getRole()
                ));
    }

    /**
     * Exchange a refresh token for a new pair. The old one stops working.
     */
    public Mono<RefreshResult> refreshToken(String refreshToken) {
        return refreshTokens.renew(refreshToken)
                .flatMap(renewed -> userRepository.findById(renewed.userId())
                        .switchIfEmpty(ServiceExceptionUtils.invalidRefreshToken())
                        .map(user -> new RefreshResult(
                                // The role is read again, so a changed role takes effect here
                                jwtUtils.generateAccessToken(user.getId(), user.getEmail(), user.getRole(), renewed.mfa()),
                                renewed.refreshToken())));
    }

    /**
     * Log out: the refresh token and everything issued from it stop working
     */
    public Mono<Void> logout(String refreshToken) {
        return refreshTokens.end(refreshToken);
    }

    /**
     * Verify OTP
     */
    public Mono<String> verifyOTP(String email, String otp) {
        log.info("OTP verification initiated for email: {}", email);

        String key = otpKey(ServiceConstants.REDIS_KEY_OTP_PREFIX, email);

        return checkOTP(key, otp)
                .then(Mono.defer(() -> userRepository.findByEmail(email)))
                .switchIfEmpty(ServiceExceptionUtils.invalidOTP())
                .flatMap(user -> {
                    user.setIsEmailVerified(true);
                    user.setUpdatedAt(TimeUtils.now());
                    return userRepository.save(user);
                })
                .flatMap(user -> redisClient.delete(key))
                .thenReturn(ServiceConstants.SUCCESS_EMAIL_VERIFIED)
                .doOnSuccess(v -> log.info("Email verified successfully for email: {}", email))
                .doOnError(e -> log.warn("OTP verification failed for email={}: {}", email, e.getMessage()));
    }

    /**
     * Resend OTP
     */
    public Mono<String> reproduceOTP(String email) {
        log.info("OTP resend initiated for email: {}", email);

        String key = otpKey(ServiceConstants.REDIS_KEY_OTP_PREFIX, email);

        // Same answer whether or not the account exists
        return limitOTPSends(key)
                .then(Mono.defer(() -> userRepository.findByEmail(email)))
                .flatMap(user -> {
                    String otp = generateOTP();
                    return storeOTP(key, otp).then(sendOTPEmail(user, otp));
                })
                .thenReturn(ServiceConstants.SUCCESS_OTP_RESENT)
                .doOnError(e -> log.error("Error resending OTP for email={}: {}", email, e.getMessage()));
    }

    /**
     * Forgot password - Send OTP to email
     */
    public Mono<String> forgotPassword(String email) {
        log.info("Forgot password initiated for email: {}", email);

        String redisKey = otpKey(ServiceConstants.REDIS_KEY_FORGOT_PASSWORD_PREFIX, email);

        // Same answer whether or not the account exists
        return limitOTPSends(redisKey)
                .then(Mono.defer(() -> userRepository.findByEmail(email)))
                .flatMap(user -> {
                    String otp = generateOTP();

                    Map<String, String> emailPayload = new HashMap<>();
                    emailPayload.put("email", email);
                    emailPayload.put("userName", user.getFullName() != null ? user.getFullName() : email);
                    emailPayload.put("otp", otp);
                    emailPayload.put("expiryMinutes", String.valueOf(ServiceConstants.OTP_EXPIRY_MINUTES));

                    RabbitMessage message = RabbitMessage.builder()
                            .eventId(UUID.randomUUID().toString())
                            .eventType(EventType.TASK_SEND_MAIL_RESET_PASSWORD)
                            .timestamp(System.currentTimeMillis())
                            .userId(String.valueOf(user.getId()))
                            .payload(emailPayload)
                            .build();

                    log.debug("Generated reset password OTP for userId: {}", user.getId());

                    return storeOTP(redisKey, otp)
                            .then(rabbitProducer.publish(RabbitTopology.mailKey(message.getEventType()), message.getEventId(), message)
                                    .doOnSuccess(v -> log.info("Reset password OTP sent to queue for userId={}, email={}", user.getId(), email))
                                    .doOnError(e -> log.error("Failed to send reset password OTP for userId={}, email={}, error={}", user.getId(), email, e.getMessage(), e))
                                    .onErrorResume(e -> Mono.empty()))
                            .doOnSuccess(v -> log.info("Forgot password OTP sent for userId: {}", user.getId()));
                })
                .thenReturn(ServiceConstants.SUCCESS_FORGOT_PASSWORD_OTP)
                .doOnError(e -> log.error("Error in forgot password for email={}: {}", email, e.getMessage(), e));
    }

    /**
     * Reset password with OTP
     */
    public Mono<String> resetPassword(String email, String otp, String newPassword) {
        log.info("Password reset initiated for email: {}", email);

        String key = otpKey(ServiceConstants.REDIS_KEY_FORGOT_PASSWORD_PREFIX, email);

        return checkOTP(key, otp)
                .then(Mono.defer(() -> userRepository.findByEmail(email)))
                .switchIfEmpty(ServiceExceptionUtils.invalidOTP())
                .flatMap(user -> {
                    user.setPasswordHash(passwordEncoder.encode(newPassword));
                    return userRepository.save(user);
                })
                .flatMap(user -> refreshTokens.endAll(user.getId()).then(redisClient.delete(key)))
                .thenReturn(ServiceConstants.SUCCESS_PASSWORD_RESET)
                .doOnSuccess(v -> log.info("Password reset successfully for email: {}", email))
                .doOnError(e -> log.warn("Password reset failed for email={}: {}", email, e.getMessage()));
    }

    /**
     * Validate access token
     */
    public Mono<ValidateResult> validateToken(String accessToken) {
        try {
            Integer userId = jwtUtils.getUserIdFromToken(accessToken);
            String email = jwtUtils.getEmailFromToken(accessToken);
            String role = jwtUtils.getRoleFromToken(accessToken);

            return Mono.just(new ValidateResult(true, userId, email, role, null));
        } catch (Exception e) {
            return Mono.just(new ValidateResult(false, null, null, null, e.getMessage()));
        }
    }

    /**
     * Change password
     */
    public Mono<String> changePassword(Integer userId, String oldPassword, String newPassword) {
        log.info("Password change initiated for userId: {}", userId);

        return userRepository.findById(userId)
                .switchIfEmpty(Mono.defer(() -> {
                    log.warn("Password change failed - user not found for userId: {}", userId);
                    return ServiceExceptionUtils.userNotFound(userId);
                }))
                .flatMap(user -> {
                    if (!passwordEncoder.matches(oldPassword, user.getPasswordHash())) {
                        log.warn("Password change failed - invalid old password for userId: {}", userId);
                        return ServiceExceptionUtils.invalidOldPassword();
                    }

                    user.setPasswordHash(passwordEncoder.encode(newPassword));
                    user.setUpdatedAt(TimeUtils.now());

                    return userRepository.save(user)
                            // Whoever knew the old password must not stay logged in
                            .then(refreshTokens.endAll(userId))
                            .then(Mono.just(ServiceConstants.SUCCESS_PASSWORD_CHANGED))
                            .doOnSuccess(v -> log.info("Password changed successfully for userId: {}", userId));
                })
                .doOnError(e -> log.error("Error changing password for userId={}: {}", userId, e.getMessage(), e));
    }

    /**
     * Get user profile
     */
    public Mono<ProfileResult> getProfile(Integer userId) {
        log.info("Fetching profile for userId: {}", userId);

        return userRepository.findById(userId)
                .switchIfEmpty(Mono.defer(() -> {
                    log.warn("Profile fetch failed - user not found for userId: {}", userId);
                    return ServiceExceptionUtils.userNotFound(userId);
                }))
                .map(user -> new ProfileResult(
                        user.getId(),
                        user.getEmail(),
                        user.getFullName(),
                        user.getPhone(),
                        user.getAddress(),
                        user.getRole(),
                        user.getIsEmailVerified(),
                        user.getCreatedAt() != null ? user.getCreatedAt().toString() : "",
                        user.getPositiveReviews() != null ? user.getPositiveReviews() : 0,
                        user.getNegativeReviews() != null ? user.getNegativeReviews() : 0
                ))
                .doOnSuccess(result -> log.info("Profile retrieved successfully for userId: {}", userId))
                .doOnError(e -> log.error("Error fetching profile for userId={}: {}", userId, e.getMessage(), e));
    }

    /**
     * Update user profile
     */
    public Mono<ProfileResult> updateProfile(Integer userId, String fullName, String phoneNumber, String address) {
        log.info("Profile update initiated for userId: {}", userId);

        return userRepository.findById(userId)
                .switchIfEmpty(Mono.defer(() -> {
                    log.warn("Profile update failed - user not found for userId: {}", userId);
                    return ServiceExceptionUtils.userNotFound(userId);
                }))
                .flatMap(user -> {
                    if (fullName != null && !fullName.isEmpty()) {
                        user.setFullName(fullName);
                    }
                    if (phoneNumber != null && !phoneNumber.isEmpty()) {
                        user.setPhone(phoneNumber);
                    }
                    if (address != null && !address.isEmpty()) {
                        user.setAddress(address);
                    }
                    user.setUpdatedAt(TimeUtils.now());

                    log.debug("Saving updated profile for userId: {}", userId);

                    return userRepository.save(user)
                            .map(savedUser -> new ProfileResult(
                                    savedUser.getId(),
                                    savedUser.getEmail(),
                                    savedUser.getFullName(),
                                    savedUser.getPhone(),
                                    savedUser.getAddress(),
                                    savedUser.getRole(),
                                    savedUser.getIsEmailVerified(),
                                    savedUser.getCreatedAt() != null ? savedUser.getCreatedAt().toString() : "",
                                    savedUser.getPositiveReviews() != null ? savedUser.getPositiveReviews() : 0,
                                    savedUser.getNegativeReviews() != null ? savedUser.getNegativeReviews() : 0
                            ))
                            .doOnSuccess(result -> log.info("Profile updated successfully for userId: {}", userId));
                })
                .doOnError(e -> log.error("Error updating profile for userId={}: {}", userId, e.getMessage(), e));
    }

    /**
     * Login with Google
     * @param mfaCode empty unless the answer to a first try was mfaRequired
     */
    public Mono<LoginResult> loginWithGoogle(String googleIdToken, String email, String fullName, String profilePicture, String mfaCode) {
        log.info("Google login initiated for email: {}", email);

        return userRepository.findByEmail(email)
                .flatMap(existingUser -> {
                    boolean needsUpdate = false;
                    if (!Boolean.TRUE.equals(existingUser.getIsEmailVerified())) {
                        // Whoever registered never proved that the address is theirs, and Google just did
                        // for this user. The password may be somebody else's, so it must stop working.
                        existingUser.setIsEmailVerified(true);
                        existingUser.setPasswordHash(passwordEncoder.encode(UUID.randomUUID().toString()));
                        needsUpdate = true;
                    }
                    if (fullName != null && !fullName.equals(existingUser.getFullName())) {
                        existingUser.setFullName(fullName);
                        needsUpdate = true;
                    }

                    if (needsUpdate) {
                        existingUser.setUpdatedAt(TimeUtils.now());
                        log.debug("Updating existing Google user: userId={}", existingUser.getId());
                        return userRepository.save(existingUser);
                    }
                    return Mono.just(existingUser);
                })
                .switchIfEmpty(
                    Mono.defer(() -> {
                        User newUser = new User();
                        newUser.setEmail(email);
                        newUser.setFullName(fullName != null ? fullName : email);
                        newUser.setPasswordHash(passwordEncoder.encode(UUID.randomUUID().toString()));
                        newUser.setRole(ServiceConstants.ROLE_BIDDER);
                        newUser.setIsEmailVerified(true);
                        newUser.setPositiveReviews(0);
                        newUser.setNegativeReviews(0);
                        newUser.setCreatedAt(TimeUtils.now());

                        log.info("Creating new user from Google login: email={}", email);
                        return userRepository.save(newUser);
                    })
                )
                .flatMap(user -> finishLogin(user, mfaCode))
                .doOnError(e -> log.error("Error during Google login for email={}: {}", email, e.getMessage(), e));
    }

    // Result classes
    public record RegisterResult(Integer userId, String email, String message) {}
    public record LoginResult(String accessToken, String refreshToken, Integer userId, String email, String fullName, String role) {
        /** Instead of tokens: ask the user for a code and log in again with it. */
        public static final LoginResult MFA_REQUIRED = new LoginResult(null, null, null, null, null, null);
    }
    public record RefreshResult(String accessToken, String refreshToken) {}
    public record ValidateResult(boolean isValid, Integer userId, String email, String role, String errorMessage) {}
    public record ProfileResult(Integer userId, String email, String fullName, String phone, String address, String role, Boolean isVerified, String createdAt, Integer positiveReviews, Integer negativeReviews) {}
}
