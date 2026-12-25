package gateway.grpc;

import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.auction.proto.auth.*;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import reactor.core.publisher.Mono;

@Component
public class UserGrpcClient {
    private static final Logger log = LoggerFactory.getLogger(UserGrpcClient.class);
    @Value("${grpc.user-service.host:localhost}")
    private String userServiceHost;

    @Value("${grpc.user-service.port:9090}")
    private int userServicePort;

    private ManagedChannel channel;
    private ReactorAuthServiceGrpc.ReactorAuthServiceStub authServiceStub;

    @PostConstruct
    public void init() {
        channel = ManagedChannelBuilder
                .forAddress(userServiceHost, userServicePort)
                .usePlaintext()
                .keepAliveTime(10, TimeUnit.SECONDS)
                .keepAliveTimeout(10, TimeUnit.SECONDS)
                .build();
        
        authServiceStub = ReactorAuthServiceGrpc.newReactorStub(channel);
        
        log.info("gRPC User Service client initialized: {}:{}", userServiceHost, userServicePort);
    }

    @PreDestroy
    public void shutdown() {
        if (channel != null && !channel.isShutdown()) {
            channel.shutdown();
            log.info("gRPC channel shutdown");
        }
    }

    // Register
    public Mono<RegisterResponse> register(RegisterRequest request) {
        log.debug("gRPC register request");
        return authServiceStub.register(Mono.just(request));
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
}
