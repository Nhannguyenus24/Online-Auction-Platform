package user.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import com.auction.constants.ServiceConstants;
import com.auction.entities.database.User;
import com.auction.entities.msg.RabbitMessage;
import com.auction.rabbitmq.services.ReactiveRabbitProducer;
import com.auction.redis.service.ReactiveRedisService;
import com.auction.utils.JwtUtils;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import user.mfa.MfaService;
import user.repository.UserRepository;

class AuthServiceOtpTest {
    private static final String EMAIL = "user@example.com";
    private static final String KEY = ServiceConstants.REDIS_KEY_FORGOT_PASSWORD_PREFIX + EMAIL;

    private final Map<String, Object> store = new HashMap<>();
    private final UserRepository users = mock(UserRepository.class);
    private final ReactiveRedisService redis = mock(ReactiveRedisService.class);
    private final ReactiveRabbitProducer rabbit = mock(ReactiveRabbitProducer.class);
    private final RefreshTokenService sessions = mock(RefreshTokenService.class);
    private final MfaService mfa = mock(MfaService.class);
    private final AuthService service = new AuthService(users, new BCryptPasswordEncoder(4), redis,
        new JwtUtils("test-secret-key-minimum-32-characters-long", 900_000, 900_000), sessions, mfa, rabbit);

    @BeforeEach
    void setUp() {
        lenient().when(redis.set(anyString(), any(), any())).thenAnswer(i -> Mono.fromSupplier(() -> {
            store.put(i.getArgument(0), i.getArgument(1));
            return true;
        }));
        lenient().when(redis.get(anyString())).thenAnswer(i -> Mono.defer(() -> Mono.justOrEmpty(store.get(i.<String>getArgument(0)))));
        lenient().when(redis.delete(anyString())).thenAnswer(i -> Mono.fromSupplier(() -> store.remove(i.<String>getArgument(0)) != null));
        lenient().when(redis.expire(anyString(), any())).thenReturn(Mono.just(true));
        lenient().when(redis.hIncrement(anyString(), anyString(), anyLong())).thenAnswer(i -> Mono.fromSupplier(
            () -> (Long) store.merge(i.getArgument(0), 1L, (a, b) -> (Long) a + (Long) b)));
        lenient().when(rabbit.publish(anyString(), anyString(), any())).thenReturn(Mono.empty());

        lenient().when(sessions.endAll(anyInt())).thenReturn(Mono.empty());

        User user = new User();
        user.setId(1);
        user.setEmail(EMAIL);
        lenient().when(users.findByEmail(anyString())).thenAnswer(
            i -> EMAIL.equalsIgnoreCase(i.getArgument(0)) ? Mono.just(user) : Mono.empty());
        lenient().when(users.existsByEmail(anyString())).thenReturn(Mono.just(false));
        lenient().when(users.save(any())).thenAnswer(i -> {
            i.<User>getArgument(0).setId(1);
            return Mono.just(i.getArgument(0));
        });
    }

    @Test
    void rightCodeStopsWorkingAfterFiveWrongGuesses() {
        store.put(KEY, "123456");
        for (int i = 0; i < 5; i++) {
            // Changing the case of the address must not start a new count
            StepVerifier.create(service.resetPassword(i % 2 == 0 ? EMAIL : "USER@example.com", "000000", "new-password"))
                .expectErrorMessage(ServiceConstants.ERROR_INVALID_OTP).verify();
        }
        StepVerifier.create(service.resetPassword(EMAIL, "123456", "new-password"))
            .expectErrorMessage(ServiceConstants.ERROR_OTP_EXPIRED).verify();
        verify(users, never()).save(any());
    }

    @Test
    void rightCodeWorksOnce() {
        store.put(KEY, "123456");
        StepVerifier.create(service.resetPassword(EMAIL, "123456", "new-password")).expectNextCount(1).verifyComplete();
        verify(sessions).endAll(1);
        StepVerifier.create(service.resetPassword(EMAIL, "123456", "new-password"))
            .expectErrorMessage(ServiceConstants.ERROR_OTP_EXPIRED).verify();
    }

    @Test
    void emailVerificationHasTheSameLimit() {
        store.put(ServiceConstants.REDIS_KEY_OTP_PREFIX + EMAIL, "123456");
        for (int i = 0; i < 5; i++) {
            StepVerifier.create(service.verifyOTP(EMAIL, "000000")).expectError().verify();
        }
        StepVerifier.create(service.verifyOTP(EMAIL, "123456")).expectError().verify();
        verify(users, never()).save(any());
    }

    @Test
    void forgotPasswordDoesNotRevealWhetherTheAccountExists() {
        String known = service.forgotPassword(EMAIL).block();
        String unknown = service.forgotPassword("nobody@example.com").block();

        assertNotNull(known);
        assertEquals(known, unknown);
        assertEquals(service.reproduceOTP(EMAIL).block(), service.reproduceOTP("nobody@example.com").block());
    }

    @Test
    void codesPerHourAreLimitedForKnownAndUnknownAddresses() {
        for (String email : new String[] {EMAIL, "nobody@example.com"}) {
            for (int i = 0; i < 5; i++) {
                service.forgotPassword(email).block();
            }
            StepVerifier.create(service.forgotPassword(email))
                .expectErrorMessage(ServiceConstants.ERROR_TOO_MANY_OTP_REQUESTS).verify();
        }
    }

    @Test
    void registrationMailsTheCodeWithEverythingTheMailerNeeds() {
        StepVerifier.create(service.register(EMAIL, "password1", "User", "", "")).expectNextCount(1).verifyComplete();

        ArgumentCaptor<RabbitMessage> sent = ArgumentCaptor.forClass(RabbitMessage.class);
        verify(rabbit).publish(anyString(), anyString(), sent.capture());
        // The consumer drops the message if any of these is missing
        for (String field : new String[] {"email", "userName", "otp", "expiryMinutes"}) {
            assertTrue(sent.getValue().getPayload().toString().contains(field), field);
        }
    }

    @Test
    void refreshTokenIsNotAcceptedAsAccessToken() {
        JwtUtils jwt = new JwtUtils("test-secret-key-minimum-32-characters-long", 900_000, 900_000);
        assertEquals(false, service.validateToken(jwt.generateRefreshToken(1, "id")).block().isValid());
    }
}
