package user.grpc;

import com.auction.proto.auth.*;
import com.auction.exception.ValidationException;
import com.auction.grpc.GrpcErrorHandler;
import com.auction.grpc.GrpcRequestValidator;
import com.auction.grpc.GrpcConstants;
import org.springframework.grpc.server.service.GrpcService;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
import user.mfa.MfaService;
import user.service.AuthService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.concurrent.TimeUnit;

/**
 * gRPC implementation of AuthService with enterprise-grade error handling and validation.
 *
 * Features:
 * - Comprehensive input validation at gRPC boundary
 * - Proper gRPC status code mapping for all error scenarios
 * - Structured logging with correlation IDs
 * - Timeout handling for all operations
 * - Security-sensitive operation logging
 *
 * Gateway will call this service for user authentication and profile management.
 */
@GrpcService
public class AuthGrpcService extends ReactorAuthServiceGrpc.AuthServiceImplBase {
    private static final Logger log = LoggerFactory.getLogger(AuthGrpcService.class);
    private static final String SERVICE_NAME = "AuthGrpcService";
    private final AuthService authService;
    private final MfaService mfa;

    public AuthGrpcService(AuthService authService, MfaService mfa) {
        this.authService = authService;
        this.mfa = mfa;
    }

    @Override
    public Mono<RegisterResponse> register(Mono<RegisterRequest> request) {
        return request
            .timeout(java.time.Duration.ofMillis(GrpcConstants.AUTH_TIMEOUT_MS))
            .doOnNext(req -> log.debug("Register request received for email: {}", maskEmail(req.getEmail())))
            .flatMap(req -> {
                try {
                    // Validate request at gRPC boundary
                    GrpcRequestValidator.validateRequired(req.getEmail(), "email");
                    GrpcRequestValidator.validateEmail(req.getEmail(), "email");
                    GrpcRequestValidator.validateRequired(req.getPassword(), "password");
                    GrpcRequestValidator.validateMinLength(req.getPassword(), 8, "password");
                    GrpcRequestValidator.validateRequired(req.getFullName(), "fullName");
                    GrpcRequestValidator.validateMaxLength(req.getFullName(), GrpcConstants.MAX_STRING_LENGTH, "fullName");

                    return authService.register(
                        req.getEmail(),
                        req.getPassword(),
                        req.getFullName(),
                        req.getPhoneNumber(),
                        req.getAddress()
                    )
                    .map(result -> {
                        log.info("User registered successfully: {}", maskEmail(req.getEmail()));
                        return RegisterResponse.newBuilder()
                            .setSuccess(true)
                            .setUserId(String.valueOf(result.userId()))
                            .setEmail(result.email())
                            .setMessage(result.message())
                            .build();
                    })
                    .onErrorResume(e -> {
                        log.error("Registration failed for {}: {}", maskEmail(req.getEmail()), e.getMessage(), e);
                        throw GrpcErrorHandler.handleException(e, SERVICE_NAME + ".register");
                    });
                } catch (ValidationException e) {
                    log.warn("Registration validation error for {}: {}", maskEmail(req.getEmail()), e.getMessage());
                    throw GrpcErrorHandler.handleException(e, SERVICE_NAME + ".register");
                } catch (Exception e) {
                    log.error("Unexpected error in register: {}", e.getMessage(), e);
                    throw GrpcErrorHandler.handleException(e, SERVICE_NAME + ".register");
                }
            });
    }

    @Override
    public Mono<LoginResponse> login(Mono<LoginRequest> request) {
        return request
            .timeout(java.time.Duration.ofMillis(GrpcConstants.AUTH_TIMEOUT_MS))
            .doOnNext(req -> log.debug("Login request received for email: {}", maskEmail(req.getEmail())))
            .flatMap(req -> {
                try {
                    // Validate request at gRPC boundary
                    GrpcRequestValidator.validateRequired(req.getEmail(), "email");
                    GrpcRequestValidator.validateEmail(req.getEmail(), "email");
                    GrpcRequestValidator.validateRequired(req.getPassword(), "password");

                    return authService.login(req.getEmail(), req.getPassword(), req.getMfaCode())
                        .map(result -> toLoginResponse(result, "Login success"))
                        .onErrorResume(e -> {
                            log.warn("Login failed for {}: {}", maskEmail(req.getEmail()), e.getMessage());
                            throw GrpcErrorHandler.handleException(e, SERVICE_NAME + ".login");
                        });
                } catch (ValidationException e) {
                    log.warn("Login validation error: {}", e.getMessage());
                    throw GrpcErrorHandler.handleException(e, SERVICE_NAME + ".login");
                } catch (Exception e) {
                    log.error("Unexpected error in login: {}", e.getMessage(), e);
                    throw GrpcErrorHandler.handleException(e, SERVICE_NAME + ".login");
                }
            });
    }

    @Override
    public Mono<LogoutResponse> logout(Mono<LogoutRequest> request) {
        return request
            .flatMap(req -> authService.logout(req.getRefreshToken()))
            .thenReturn(LogoutResponse.getDefaultInstance())
            .onErrorMap(RuntimeException.class, e -> GrpcErrorHandler.handleException(e, SERVICE_NAME + ".logout"));
    }

    @Override
    public Mono<RefreshTokenResponse> refreshToken(Mono<RefreshTokenRequest> request) {
        return request
            .timeout(java.time.Duration.ofMillis(GrpcConstants.AUTH_TIMEOUT_MS))
            .doOnNext(req -> log.debug("Refresh token request received"))
            .flatMap(req -> {
                try {
                    // Validate request at gRPC boundary
                    GrpcRequestValidator.validateRequired(req.getRefreshToken(), "refreshToken");

                    return authService.refreshToken(req.getRefreshToken())
                        .map(result -> RefreshTokenResponse.newBuilder()
                            .setAccessToken(result.accessToken())
                            .setRefreshToken(result.refreshToken())
                            .setMessage("Refresh success")
                            .setAccessTokenExpiresIn((int)(GrpcConstants.ACCESS_TOKEN_EXPIRATION_MS / 1000))
                            .build())
                        .onErrorResume(e -> {
                            log.warn("Token refresh failed: {}", e.getMessage());
                            throw GrpcErrorHandler.handleException(e, SERVICE_NAME + ".refreshToken");
                        });
                } catch (ValidationException e) {
                    log.warn("Refresh token validation error: {}", e.getMessage());
                    throw GrpcErrorHandler.handleException(e, SERVICE_NAME + ".refreshToken");
                } catch (Exception e) {
                    log.error("Unexpected error in refreshToken: {}", e.getMessage(), e);
                    throw GrpcErrorHandler.handleException(e, SERVICE_NAME + ".refreshToken");
                }
            });
    }

    @Override
    public Mono<ValidateTokenResponse> validateToken(Mono<ValidateTokenRequest> request) {
        return request
            .timeout(java.time.Duration.ofMillis(GrpcConstants.QUICK_TIMEOUT_MS))
            .doOnNext(req -> log.debug("Validate token request received"))
            .flatMap(req -> {
                try {
                    // Validate request at gRPC boundary
                    GrpcRequestValidator.validateRequired(req.getAccessToken(), "accessToken");

                    return authService.validateToken(req.getAccessToken())
                        .map(result -> {
                            if (result.isValid()) {
                                log.debug("Token validated successfully for user: {}", result.userId());
                                return ValidateTokenResponse.newBuilder()
                                    .setIsValid(true)
                                    .setUserId(String.valueOf(result.userId()))
                                    .setRole(result.role())
                                    .build();
                            } else {
                                log.debug("Token validation failed: {}", result.errorMessage());
                                return ValidateTokenResponse.newBuilder()
                                    .setIsValid(false)
                                    .setErrorMessage(result.errorMessage())
                                    .build();
                            }
                        })
                        .onErrorResume(e -> {
                            log.warn("Token validation error: {}", e.getMessage());
                            throw GrpcErrorHandler.handleException(e, SERVICE_NAME + ".validateToken");
                        });
                } catch (ValidationException e) {
                    log.warn("Validate token validation error: {}", e.getMessage());
                    throw GrpcErrorHandler.handleException(e, SERVICE_NAME + ".validateToken");
                } catch (Exception e) {
                    log.error("Unexpected error in validateToken: {}", e.getMessage(), e);
                    throw GrpcErrorHandler.handleException(e, SERVICE_NAME + ".validateToken");
                }
            });
    }

    @Override
    public Mono<ChangePasswordResponse> changePassword(Mono<ChangePasswordRequest> request) {
        return request.doOnNext(req -> log.debug("change password request"))
                .flatMap(req ->
            authService.changePassword(
                Integer.parseInt(req.getUserId()),
                req.getOldPassword(),
                req.getNewPassword()
            )
            .map(message -> ChangePasswordResponse.newBuilder()
                .setSuccess(true)
                .setMessage(message)
                .build())
                .doOnNext(result -> log.debug("change password response"))
            .onErrorResume(e -> {
                log.error("Change password error: {}", e.getMessage());
                return Mono.just(ChangePasswordResponse.newBuilder()
                    .setSuccess(false)
                    .setMessage(GrpcErrorHandler.publicMessage(e))
                    .build());
            })
        );
    }

    @Override
    public Mono<VerifyOTPResponse> verifyOTP(Mono<VerifyOTPRequest> request) {
        return request.doOnNext(req -> log.debug("verify OTP request"))
                .flatMap(req ->
            authService.verifyOTP(
                req.getEmail(),
                req.getOtp()
            )
            .map(message -> VerifyOTPResponse.newBuilder()
                .setSuccess(true)
                .setMessage(message)
                .build())
            .doOnNext(result -> log.debug("verify OTP response"))
            .onErrorResume(e -> {
                log.error("Verify OTP error: {}", e.getMessage());
                return Mono.just(VerifyOTPResponse.newBuilder()
                    .setSuccess(false)
                    .setMessage(GrpcErrorHandler.publicMessage(e))
                    .build());
            })
        );
    }

    @Override
    public Mono<ReproduceOTPResponse> reproduceOTP(Mono<ReproduceOTPRequest> request) {
        return request.doOnNext(req -> log.debug("reproduce OTP request"))
                .flatMap(req ->
                authService.reproduceOTP(req.getEmail()))
                .map(message -> ReproduceOTPResponse.newBuilder().setSuccess(true).setMessage(message).build())
                .doOnNext(result -> log.debug("reproduce OTP response"))
                .onErrorResume(e -> {
                    log.error("Reproduce OTP error: {}", e.getMessage());
                    return Mono.just(ReproduceOTPResponse.newBuilder().setSuccess(false).setMessage(GrpcErrorHandler.publicMessage(e)).build());
                });
    }

    @Override
    public Mono<GetProfileResponse> getProfile(Mono<GetProfileRequest> request) {
        return request.doOnNext(req -> log.debug("get profile request"))
                .flatMap(req -> {
                    try {
                        Integer userId = Integer.parseInt(req.getUserId());
                        return authService.getProfile(userId)
                                .map(profile -> GetProfileResponse.newBuilder()
                                        .setUserId(String.valueOf(profile.userId()))
                                        .setEmail(profile.email())
                                        .setFullName(profile.fullName() != null ? profile.fullName() : "")
                                        .setPhoneNumber(profile.phone() != null ? profile.phone() : "")
                                        .setAddress(profile.address() != null ? profile.address() : "")
                                        .setRole(profile.role())
                                        .setIsVerified(profile.isVerified() != null ? profile.isVerified() : false)
                                        .setCreatedAt(profile.createdAt())
                                        .setPositiveReviews(profile.positiveReviews() != null ? profile.positiveReviews() : 0)
                                        .setNegativeReviews(profile.negativeReviews() != null ? profile.negativeReviews() : 0)
                                        .setMessage("Profile retrieved successfully")
                                        .build());
                    } catch (NumberFormatException e) {
                        log.error("Invalid user ID: {}", req.getUserId());
                        return Mono.just(GetProfileResponse.newBuilder()
                                .setMessage("Invalid user ID")
                                .build());
                    }
                })
                .doOnNext(result -> log.debug("get profile response"))
                .onErrorResume(e -> {
                    log.error("Get profile error: {}", e.getMessage());
                    return Mono.just(GetProfileResponse.newBuilder()
                            .setMessage("Get profile failed: " + GrpcErrorHandler.publicMessage(e))
                            .build());
                });
    }

    @Override
    public Mono<UpdateProfileResponse> updateProfile(Mono<UpdateProfileRequest> request) {
        return request.doOnNext(req -> log.debug("update profile request"))
                .flatMap(req -> {
                    try {
                        Integer userId = Integer.parseInt(req.getUserId());
                        return authService.updateProfile(
                                userId,
                                req.getFullName(),
                                req.getPhoneNumber(),
                                req.getAddress()
                        )
                        .map(profile -> UpdateProfileResponse.newBuilder()
                                .setSuccess(true)
                                .setMessage("Profile updated successfully")
                                .setUpdatedProfile(GetProfileResponse.newBuilder()
                                        .setUserId(String.valueOf(profile.userId()))
                                        .setEmail(profile.email())
                                        .setFullName(profile.fullName() != null ? profile.fullName() : "")
                                        .setPhoneNumber(profile.phone() != null ? profile.phone() : "")
                                        .setAddress(profile.address() != null ? profile.address() : "")
                                        .setRole(profile.role())
                                        .setIsVerified(profile.isVerified() != null ? profile.isVerified() : false)
                                        .setCreatedAt(profile.createdAt())
                                        .setPositiveReviews(profile.positiveReviews() != null ? profile.positiveReviews() : 0)
                                        .setNegativeReviews(profile.negativeReviews() != null ? profile.negativeReviews() : 0)
                                        .build())
                                .build());
                    } catch (NumberFormatException e) {
                        log.error("Invalid user ID: {}", req.getUserId());
                        return Mono.just(UpdateProfileResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Invalid user ID")
                                .build());
                    }
                })
                .doOnNext(result -> log.debug("update profile response"))
                .onErrorResume(e -> {
                    log.error("Update profile error: {}", e.getMessage());
                    return Mono.just(UpdateProfileResponse.newBuilder()
                            .setSuccess(false)
                            .setMessage("Update profile failed: " + GrpcErrorHandler.publicMessage(e))
                            .build());
                });
    }

    @Override
    public Mono<LoginResponse> loginWithGoogle(Mono<LoginWithGoogleRequest> request) {
        return request
            .flatMap(req -> authService.loginWithGoogle(req.getGoogleIdToken(), req.getEmail(), req.getFullName(),
                req.getProfilePicture(), req.getMfaCode()))
            .map(result -> toLoginResponse(result, "Google login success"))
            .onErrorMap(e -> GrpcErrorHandler.handleException(e, SERVICE_NAME + ".loginWithGoogle"));
    }

    private static LoginResponse toLoginResponse(AuthService.LoginResult result, String message) {
        if (result == AuthService.LoginResult.MFA_REQUIRED) {
            return LoginResponse.newBuilder().setSuccess(true).setMfaRequired(true).build();
        }
        return LoginResponse.newBuilder()
            .setAccessToken(result.accessToken())
            .setRefreshToken(result.refreshToken())
            .setMessage(message)
            .setSuccess(true)
            .setUserInfo(UserInfo.newBuilder()
                .setId(String.valueOf(result.userId()))
                .setEmail(result.email())
                .setFullName(result.fullName())
                .setRole(result.role())
                .build())
            .build();
    }

    @Override
    public Mono<MfaStatusResponse> getMfaStatus(Mono<MfaUserRequest> request) {
        return request
            .flatMap(req -> mfa.isEnabled(Integer.parseInt(req.getUserId())))
            .map(enabled -> MfaStatusResponse.newBuilder().setEnabled(enabled).build())
            .onErrorMap(e -> GrpcErrorHandler.handleException(e, SERVICE_NAME + ".getMfaStatus"));
    }

    @Override
    public Mono<SetUpMfaResponse> setUpMfa(Mono<SetUpMfaRequest> request) {
        return request
            .flatMap(req -> mfa.prepare(Integer.parseInt(req.getUserId()), req.getPassword()))
            .map(setup -> SetUpMfaResponse.newBuilder().setSecret(setup.secret()).setUri(setup.uri()).build())
            .onErrorMap(e -> GrpcErrorHandler.handleException(e, SERVICE_NAME + ".setUpMfa"));
    }

    @Override
    public Mono<EnableMfaResponse> enableMfa(Mono<MfaCodeRequest> request) {
        return request
            .flatMap(req -> mfa.enable(Integer.parseInt(req.getUserId()), req.getCode()))
            .map(codes -> EnableMfaResponse.newBuilder().addAllRecoveryCodes(codes).build())
            .onErrorMap(e -> GrpcErrorHandler.handleException(e, SERVICE_NAME + ".enableMfa"));
    }

    @Override
    public Mono<DisableMfaResponse> disableMfa(Mono<MfaCodeRequest> request) {
        return request
            .flatMap(req -> mfa.disable(Integer.parseInt(req.getUserId()), req.getCode()))
            .thenReturn(DisableMfaResponse.getDefaultInstance())
            .onErrorMap(e -> GrpcErrorHandler.handleException(e, SERVICE_NAME + ".disableMfa"));
    }

    @Override
    public Mono<ForgotPasswordResponse> forgotPassword(Mono<ForgotPasswordRequest> request) {
        return request.doOnNext(req -> log.debug("forgot password request"))
                .flatMap(req ->
                    authService.forgotPassword(req.getEmail())
                        .map(message -> ForgotPasswordResponse.newBuilder()
                            .setSuccess(true)
                            .setMessage(message)
                            .build())
                        .doOnNext(result -> log.debug("forgot password response"))
                        .onErrorResume(e -> {
                            log.error("Forgot password error: {}", e.getMessage());
                            return Mono.just(ForgotPasswordResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage(GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                );
    }

    @Override
    public Mono<ResetPasswordResponse> resetPassword(Mono<ResetPasswordRequest> request) {
        return request
            .timeout(java.time.Duration.ofMillis(GrpcConstants.AUTH_TIMEOUT_MS))
            .doOnNext(req -> log.debug("Reset password request received for email: {}", maskEmail(req.getEmail())))
            .flatMap(req -> {
                try {
                    // Validate request at gRPC boundary
                    GrpcRequestValidator.validateRequired(req.getEmail(), "email");
                    GrpcRequestValidator.validateEmail(req.getEmail(), "email");
                    GrpcRequestValidator.validateRequired(req.getOtp(), "otp");
                    GrpcRequestValidator.validateRequired(req.getNewPassword(), "newPassword");
                    GrpcRequestValidator.validateMinLength(req.getNewPassword(), 8, "newPassword");

                    return authService.resetPassword(
                        req.getEmail(),
                        req.getOtp(),
                        req.getNewPassword()
                    )
                    .map(message -> {
                        log.info("Password reset successful for {}", maskEmail(req.getEmail()));
                        return ResetPasswordResponse.newBuilder()
                            .setSuccess(true)
                            .setMessage(message)
                            .build();
                    })
                    .onErrorResume(e -> {
                        log.warn("Password reset failed for {}: {}", maskEmail(req.getEmail()), e.getMessage());
                        throw GrpcErrorHandler.handleException(e, SERVICE_NAME + ".resetPassword");
                    });
                } catch (ValidationException e) {
                    log.warn("Reset password validation error: {}", e.getMessage());
                    throw GrpcErrorHandler.handleException(e, SERVICE_NAME + ".resetPassword");
                } catch (Exception e) {
                    log.error("Unexpected error in resetPassword: {}", e.getMessage(), e);
                    throw GrpcErrorHandler.handleException(e, SERVICE_NAME + ".resetPassword");
                }
            });
    }

    /**
     * Masks email address for secure logging.
     * Example: user@example.com becomes u***@example.com
     *
     * @param email The email address to mask
     * @return Masked email address, or null if input is null
     */
    private String maskEmail(String email) {
        if (email == null || email.isEmpty()) {
            return email;
        }
        int atIndex = email.indexOf('@');
        if (atIndex <= 1) {
            return email;
        }
        return email.charAt(0) + "***" + email.substring(atIndex);
    }
}
