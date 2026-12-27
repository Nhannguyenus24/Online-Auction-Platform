package gateway.grpc;


import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import com.auction.proto.auth.*;

import io.grpc.ManagedChannel;
import reactor.core.publisher.Mono;

@Component
public class UserGrpcClient {
    private static final Logger log = LoggerFactory.getLogger(UserGrpcClient.class);
    private final ReactorAuthServiceGrpc.ReactorAuthServiceStub authServiceStub;

    public UserGrpcClient(@Qualifier("userChannel") ManagedChannel channel) {
        authServiceStub = ReactorAuthServiceGrpc.newReactorStub(channel);
    }

    // Register
    public Mono<RegisterResponse> register(RegisterRequest request) {
        log.debug("gRPC register request");
        return authServiceStub.register(Mono.just(request));
    }

    // Logout
    public Mono<LogoutResponse> logout(LogoutRequest request) {
        return authServiceStub.logout(Mono.just(request));
    }

    // Login
    public Mono<LoginResponse> login(LoginRequest request) {
        log.debug("gRPC login request");
        return authServiceStub.login(Mono.just(request));
    }

    // Refresh Token
    public Mono<RefreshTokenResponse> refreshToken(RefreshTokenRequest request) {
        log.debug("gRPC refreshToken request");
        return authServiceStub.refreshToken(Mono.just(request));
    }

    // Validate Token
    public Mono<ValidateTokenResponse> validateToken(ValidateTokenRequest request) {
        log.debug("gRPC validateToken request");
        return authServiceStub.validateToken(Mono.just(request));
    }

    // Change Password
    public Mono<ChangePasswordResponse> changePassword(ChangePasswordRequest request) {
        log.debug("gRPC changePassword request");
        return authServiceStub.changePassword(Mono.just(request));
    }

    // Verify OTP
    public Mono<VerifyOTPResponse> verifyOTP(VerifyOTPRequest request) {
        log.debug("gRPC verifyOTP request");
        return authServiceStub.verifyOTP(Mono.just(request));
    }

    // Reproduce OTP
    public Mono<ReproduceOTPResponse> reproduceOTP(ReproduceOTPRequest request) {
        log.debug("gRPC reproduceOTP request");
        return authServiceStub.reproduceOTP(Mono.just(request));
    }

    // Get Profile
    public Mono<GetProfileResponse> getProfile(GetProfileRequest request) {
        log.debug("gRPC getProfile request");
        return authServiceStub.getProfile(Mono.just(request));
    }

    // Update Profile
    public Mono<UpdateProfileResponse> updateProfile(UpdateProfileRequest request) {
        log.debug("gRPC updateProfile request");
        return authServiceStub.updateProfile(Mono.just(request));
    }

    // Login with Google
    public Mono<LoginResponse> loginWithGoogle(LoginWithGoogleRequest request) {
        log.debug("gRPC loginWithGoogle request");
        return authServiceStub.loginWithGoogle(Mono.just(request));
    }

    // Forgot Password
    public Mono<ForgotPasswordResponse> forgotPassword(ForgotPasswordRequest request) {
        log.debug("gRPC forgotPassword request");
        return authServiceStub.forgotPassword(Mono.just(request));
    }

    // Reset Password
    public Mono<ResetPasswordResponse> resetPassword(ResetPasswordRequest request) {
        log.debug("gRPC resetPassword request");
        return authServiceStub.resetPassword(Mono.just(request));
    }

    // Two-step login
    public Mono<MfaStatusResponse> getMfaStatus(MfaUserRequest request) {
        return authServiceStub.getMfaStatus(Mono.just(request));
    }

    public Mono<SetUpMfaResponse> setUpMfa(SetUpMfaRequest request) {
        return authServiceStub.setUpMfa(Mono.just(request));
    }

    public Mono<EnableMfaResponse> enableMfa(MfaCodeRequest request) {
        return authServiceStub.enableMfa(Mono.just(request));
    }

    public Mono<DisableMfaResponse> disableMfa(MfaCodeRequest request) {
        return authServiceStub.disableMfa(Mono.just(request));
    }
}
