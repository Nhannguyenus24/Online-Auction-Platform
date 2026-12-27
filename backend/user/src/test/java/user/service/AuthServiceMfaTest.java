package user.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import com.auction.constants.ServiceConstants;
import com.auction.entities.database.User;
import com.auction.exception.AuthenticationException;
import com.auction.rabbitmq.services.ReactiveRabbitProducer;
import com.auction.redis.service.ReactiveRedisService;
import com.auction.utils.JwtUtils;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import user.mfa.MfaService;
import user.repository.UserRepository;
import user.service.AuthService.LoginResult;

class AuthServiceMfaTest {
    private static final String EMAIL = "admin@example.com";

    private final UserRepository users = mock(UserRepository.class);
    private final RefreshTokenService sessions = mock(RefreshTokenService.class);
    private final MfaService mfa = mock(MfaService.class);
    private final JwtUtils jwt = new JwtUtils("test-secret-key-minimum-32-characters-long", 900_000, 900_000);
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder(4);
    private final AuthService service = new AuthService(users, passwords, mock(ReactiveRedisService.class), jwt,
        sessions, mfa, mock(ReactiveRabbitProducer.class));

    @BeforeEach
    void setUp() {
        User user = new User();
        user.setId(1);
        user.setEmail(EMAIL);
        user.setFullName("Admin");
        user.setRole("admin");
        user.setIsEmailVerified(true);
        user.setPasswordHash(passwords.encode("right"));
        when(users.findByEmail(EMAIL)).thenReturn(Mono.just(user));
        when(sessions.start(anyInt(), anyBoolean())).thenReturn(Mono.just("refresh"));
        when(mfa.isEnabled(1)).thenReturn(Mono.just(true));
        when(mfa.check(anyInt(), anyString())).thenReturn(Mono.error(new AuthenticationException("wrong code")));
        when(mfa.check(1, "123456")).thenReturn(Mono.empty());
    }

    private Object mfaClaim(LoginResult result) {
        return jwt.validateAccessToken(result.accessToken()).getClaim(JwtUtils.MFA_CLAIM);
    }

    @Test
    void noSessionStartsWithoutTheCode() {
        assertSame(LoginResult.MFA_REQUIRED, service.login(EMAIL, "right", "").block());
        assertSame(LoginResult.MFA_REQUIRED, service.loginWithGoogle("t", EMAIL, "Admin", "", "").block());
        StepVerifier.create(service.login(EMAIL, "right", "000000")).expectErrorMessage("wrong code").verify();
        StepVerifier.create(service.loginWithGoogle("t", EMAIL, "Admin", "", "000000")).expectErrorMessage("wrong code").verify();
        verify(sessions, never()).start(anyInt(), anyBoolean());
    }

    @Test
    void aWrongPasswordDoesNotTellThatACodeIsNeeded() {
        StepVerifier.create(service.login(EMAIL, "wrong", "123456"))
            .expectErrorMessage(ServiceConstants.ERROR_INVALID_CREDENTIALS).verify();
        verify(mfa, never()).isEnabled(anyInt());
        verify(mfa, never()).check(anyInt(), any());
    }

    @Test
    void theTokenSaysWhetherACodeWasEntered() {
        assertEquals(true, mfaClaim(service.login(EMAIL, "right", "123456").block()));
        verify(sessions).start(1, true);
        when(mfa.isEnabled(1)).thenReturn(Mono.just(false));
        assertEquals(false, mfaClaim(service.login(EMAIL, "right", "").block()));
        verify(sessions).start(1, false);
    }

    @Test
    void anUnknownAddressLooksLikeAWrongPassword() {
        when(users.findByEmail("nobody@example.com")).thenReturn(Mono.empty());
        StepVerifier.create(service.login("nobody@example.com", "right", ""))
            .expectErrorMessage(ServiceConstants.ERROR_INVALID_CREDENTIALS).verify();
    }

    @Test
    void googleTakesAnUnverifiedAccountAwayFromWhoeverRegisteredIt() {
        User squatted = new User();
        squatted.setId(2);
        squatted.setEmail("victim@example.com");
        squatted.setFullName("Victim");
        squatted.setRole("bidder");
        squatted.setIsEmailVerified(false);
        squatted.setPasswordHash(passwords.encode("attacker's"));
        when(users.findByEmail("victim@example.com")).thenReturn(Mono.just(squatted));
        when(users.save(squatted)).thenReturn(Mono.just(squatted));
        when(mfa.isEnabled(2)).thenReturn(Mono.just(false));

        service.loginWithGoogle("t", "victim@example.com", "Victim", "", "").block();

        assertEquals(true, squatted.getIsEmailVerified());
        StepVerifier.create(service.login("victim@example.com", "attacker's", ""))
            .expectErrorMessage(ServiceConstants.ERROR_INVALID_CREDENTIALS).verify();
    }
}
