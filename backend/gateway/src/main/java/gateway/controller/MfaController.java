package gateway.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.auction.dto.ApiResponse;
import com.auction.proto.auth.MfaCodeRequest;
import com.auction.proto.auth.MfaUserRequest;
import com.auction.proto.auth.SetUpMfaRequest;

import gateway.grpc.UserGrpcClient;
import io.grpc.StatusRuntimeException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import reactor.core.publisher.Mono;

/** Two-step login of the logged-in user. WebSecurityConfig lets nobody else in here. */
@RestController
@RequestMapping("/api/auth/mfa")
@Tag(name = "Two-step login")
@SecurityRequirement(name = "bearerAuth")
public class MfaController {
    private final UserGrpcClient users;

    public MfaController(UserGrpcClient users) {
        this.users = users;
    }

    public record PasswordDto(@NotBlank @Size(max = 200) String password) {}
    public record CodeDto(@NotBlank @Size(max = 40) String code) {}
    public record StatusDto(boolean enabled) {}
    public record SetupDto(String secret, String uri) {}
    public record RecoveryCodesDto(List<String> recoveryCodes) {}

    @GetMapping
    @Operation(summary = "Whether two-step login is on")
    public Mono<ApiResponse<StatusDto>> status(Authentication user) {
        return users.getMfaStatus(MfaUserRequest.newBuilder().setUserId(user.getName()).build())
            .map(status -> ApiResponse.ok(new StatusDto(status.getEnabled())));
    }

    @PostMapping("/setup")
    @Operation(summary = "Get a secret for an authenticator app", description = "Changes nothing until the first code is sent to /enable")
    public Mono<ApiResponse<SetupDto>> setUp(Authentication user, @Valid @RequestBody PasswordDto body) {
        return users.setUpMfa(SetUpMfaRequest.newBuilder().setUserId(user.getName()).setPassword(body.password()).build())
            .map(setup -> ApiResponse.ok(new SetupDto(setup.getSecret(), setup.getUri())));
    }

    @PostMapping("/enable")
    @Operation(summary = "Turn on two-step login", description = "Returns the recovery codes, once. Ends every session")
    public Mono<ApiResponse<RecoveryCodesDto>> enable(Authentication user, @Valid @RequestBody CodeDto body) {
        return users.enableMfa(code(user, body))
            .map(enabled -> ApiResponse.ok(new RecoveryCodesDto(enabled.getRecoveryCodesList())));
    }

    @PostMapping("/disable")
    @Operation(summary = "Turn off two-step login", description = "Ends every session")
    public Mono<ApiResponse<Void>> disable(Authentication user, @Valid @RequestBody CodeDto body) {
        return users.disableMfa(code(user, body)).map(done -> ApiResponse.<Void>ok(null));
    }

    private static MfaCodeRequest code(Authentication user, CodeDto body) {
        return MfaCodeRequest.newBuilder().setUserId(user.getName()).setCode(body.code()).build();
    }

    /** A wrong code is a 400: on 401 the frontend would renew its token and try again. */
    @ExceptionHandler
    ResponseEntity<ApiResponse<Void>> handle(StatusRuntimeException e) {
        HttpStatus status = switch (e.getStatus().getCode()) {
            case UNAUTHENTICATED, INVALID_ARGUMENT, FAILED_PRECONDITION -> HttpStatus.BAD_REQUEST;
            case RESOURCE_EXHAUSTED -> HttpStatus.TOO_MANY_REQUESTS;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
        String message = status.is5xxServerError() ? "Something went wrong. Please try again later."
            : e.getStatus().getDescription();
        return ResponseEntity.status(status).body(ApiResponse.error(status.value(), message));
    }
}
