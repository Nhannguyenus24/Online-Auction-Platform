package user.mfa;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.auction.exception.AuthenticationException;
import com.auction.exception.GrpcException;
import com.auction.exception.ServiceException;
import com.auction.exception.ServiceException.ServiceErrorType;
import com.auction.redis.service.ReactiveRedisService;
import com.auction.utils.TimeUtils;

import io.grpc.Status;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import user.mfa.MfaRepository.UserMfa;
import user.repository.UserRepository;
import user.service.RefreshTokenService;

/** Two-step login: after the password, a code of an authenticator app or a recovery code. */
@Service
public class MfaService {
    private static final Logger log = LoggerFactory.getLogger(MfaService.class);

    static final String WRONG_CODE = "The code is wrong or was already used";
    private static final String ISSUER = "Online Auction";
    private static final int SECRET_BYTES = 20;
    private static final int RECOVERY_CODES = 10;
    private static final int RECOVERY_CODE_BYTES = 10;
    private static final int MAX_ATTEMPTS = 5;
    private static final Duration ATTEMPTS_WINDOW = Duration.ofMinutes(15);

    private final SecureRandom random = new SecureRandom();
    private final MfaRepository repository;
    private final SecretCipher cipher;
    private final UserRepository users;
    private final BCryptPasswordEncoder passwords;
    private final RefreshTokenService sessions;
    private final ReactiveRedisService redis;

    MfaService(MfaRepository repository, SecretCipher cipher, UserRepository users, BCryptPasswordEncoder passwords,
               RefreshTokenService sessions, ReactiveRedisService redis) {
        this.repository = repository;
        this.cipher = cipher;
        this.users = users;
        this.passwords = passwords;
        this.sessions = sessions;
        this.redis = redis;
    }

    /** @param uri what the QR code for the app contains */
    public record Setup(String secret, String uri) {}

    public Mono<Boolean> isEnabled(int userId) {
        return repository.find(userId).map(mfa -> mfa.enabledAt() != null).defaultIfEmpty(false);
    }

    /**
     * Prepare it: the user adds the secret to an app, then calls {@link #enable}. Asks for
     * the password, or somebody with a stolen session could lock the owner out.
     */
    public Mono<Setup> prepare(int userId, String password) {
        return countAttempt(userId)
            .then(Mono.defer(() -> users.findById(userId)))
            .filter(user -> passwords.matches(password, user.getPasswordHash()))
            .switchIfEmpty(Mono.error(() -> new AuthenticationException("The password is wrong")))
            .flatMap(user -> isEnabled(userId)
                .flatMap(enabled -> enabled ? Mono.<Setup>error(alreadyOn()) : Mono.defer(() -> {
                    byte[] secret = randomBytes(SECRET_BYTES);
                    String text = Totp.base32(secret);
                    String uri = "otpauth://totp/" + encode(ISSUER) + ":" + encode(user.getEmail())
                        + "?secret=" + text + "&issuer=" + encode(ISSUER);
                    return repository.prepare(userId, cipher.encrypt(userId, secret))
                        .then(forgetAttempts(userId))
                        .thenReturn(new Setup(text, uri));
                })));
    }

    /**
     * Turn it on with a first code, which proves that the app works. Ends every session,
     * because none of them was started with a code.
     *
     * @return the recovery codes, which cannot be shown again
     */
    @Transactional
    public Mono<List<String>> enable(int userId, String code) {
        return countAttempt(userId)
            .then(Mono.defer(() -> repository.find(userId)))
            .switchIfEmpty(Mono.error(() -> new ServiceException(ServiceErrorType.PRECONDITION_FAILED,
                "Set up two-step login first")))
            .flatMap(mfa -> {
                if (mfa.enabledAt() != null) {
                    return Mono.error(alreadyOn());
                }
                long step = matchingStep(mfa, normalize(code));
                if (step < 0) {
                    return Mono.error(new AuthenticationException(WRONG_CODE));
                }
                return repository.enable(userId, mfa.secret(), step, TimeUtils.now());
            })
            .flatMap(changed -> changed == 1 ? newRecoveryCodes(userId) : Mono.<List<String>>error(alreadyOn()))
            .flatMap(codes -> sessions.endAll(userId).then(forgetAttempts(userId)).thenReturn(codes))
            .doOnSuccess(codes -> log.info("Two-step login turned on [userId={}]", userId));
    }

    /** Turn it off, which needs a code too, and end every session. */
    @Transactional
    public Mono<Void> disable(int userId, String code) {
        return check(userId, code)
            .then(repository.deleteRecoveryCodes(userId))
            .then(repository.delete(userId))
            .then(sessions.endAll(userId))
            .doOnSuccess(v -> log.info("Two-step login turned off [userId={}]", userId));
    }

    /** Use up a code. Fails unless it is right. Only for accounts that have turned it on. */
    public Mono<Void> check(int userId, String code) {
        String entered = normalize(code);
        return countAttempt(userId)
            .then(Mono.defer(() -> repository.find(userId)))
            .filter(mfa -> mfa.enabledAt() != null)
            .switchIfEmpty(Mono.error(() -> new ServiceException(ServiceErrorType.PRECONDITION_FAILED,
                "Two-step login is off")))
            .flatMap(mfa -> {
                if (!entered.matches("\\d{6}")) {
                    return repository.useRecoveryCode(userId, hash(entered))
                        .doOnNext(used -> log.info("Recovery code entered [userId={}, valid={}]", userId, used == 1));
                }
                long step = matchingStep(mfa, entered);
                return step < 0 ? Mono.just(0) : repository.useStep(userId, step);
            })
            .flatMap(used -> used == 1 ? forgetAttempts(userId) : Mono.error(new AuthenticationException(WRONG_CODE)));
    }

    private long matchingStep(UserMfa mfa, String code) {
        return Totp.matchingStep(cipher.decrypt(mfa.userId(), mfa.secret()), code, System.currentTimeMillis() / 1000);
    }

    private Mono<List<String>> newRecoveryCodes(int userId) {
        List<String> codes = Stream.generate(() -> Totp.base32(randomBytes(RECOVERY_CODE_BYTES)))
            .limit(RECOVERY_CODES).toList();
        return repository.deleteRecoveryCodes(userId)
            // One at a time: they share the transaction's connection
            .thenMany(Flux.fromIterable(codes).concatMap(code -> repository.addRecoveryCode(userId, hash(code))))
            .then(Mono.just(codes.stream().map(code -> String.join("-", code.split("(?<=\\G.{4})"))).toList()));
    }

    /** Counted before looking at the code, so guessing in parallel gives no extra attempts. */
    private Mono<Void> countAttempt(int userId) {
        String key = attemptsKey(userId);
        return redis.hIncrement(key, "count", 1)
            .flatMap(attempts -> redis.expire(key, ATTEMPTS_WINDOW).thenReturn(attempts))
            .flatMap(attempts -> attempts <= MAX_ATTEMPTS ? Mono.<Void>empty()
                : Mono.<Void>error(new GrpcException(Status.RESOURCE_EXHAUSTED, "TOO_MANY_ATTEMPTS",
                    "Too many wrong codes. Try again in " + ATTEMPTS_WINDOW.toMinutes() + " minutes", (String) null)));
    }

    private Mono<Void> forgetAttempts(int userId) {
        return redis.delete(attemptsKey(userId)).then();
    }

    /** A new key every window, so more attempts do not make the wait longer. */
    private static String attemptsKey(int userId) {
        return "mfa:attempts:" + userId + ":" + System.currentTimeMillis() / ATTEMPTS_WINDOW.toMillis();
    }

    private static ServiceException alreadyOn() {
        return new ServiceException(ServiceErrorType.PRECONDITION_FAILED, "Two-step login is already on");
    }

    private static String normalize(String code) {
        return code.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
    }

    private byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        random.nextBytes(bytes);
        return bytes;
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String hash(String code) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
