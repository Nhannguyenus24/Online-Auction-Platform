package user.mfa;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import com.auction.entities.database.User;
import com.auction.redis.service.ReactiveRedisService;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import user.mfa.MfaRepository.UserMfa;
import user.repository.UserRepository;
import user.service.RefreshTokenService;

class MfaServiceTest {
    private static final int USER = 7;
    private static final String KEY = "0123456789abcdef".repeat(4);

    private final MfaRepository repository = mock(MfaRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final RefreshTokenService sessions = mock(RefreshTokenService.class);
    private final ReactiveRedisService redis = mock(ReactiveRedisService.class);
    private final SecretCipher cipher = new SecretCipher(KEY);
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder(4);
    private final MfaService service = new MfaService(repository, cipher, users, passwords, sessions, redis);

    private UserMfa row;
    private final Set<String> recoveryCodes = new HashSet<>();
    private final Map<String, Long> counters = new HashMap<>();

    @BeforeEach
    void inMemoryStores() {
        lenient().when(repository.find(USER)).thenAnswer(i -> Mono.defer(() -> Mono.justOrEmpty(row)));
        lenient().when(repository.prepare(anyInt(), anyString())).thenAnswer(i -> Mono.fromSupplier(() -> {
            row = new UserMfa(USER, i.getArgument(1), null, 0L);
            return 1;
        }));
        lenient().when(repository.enable(anyInt(), anyString(), anyLong(), any())).thenAnswer(i -> Mono.fromSupplier(() -> {
            row = new UserMfa(USER, row.secret(), i.getArgument(3), i.getArgument(2));
            return 1;
        }));
        lenient().when(repository.useStep(anyInt(), anyLong())).thenAnswer(i -> Mono.fromSupplier(() -> {
            if (row.lastStep() >= i.<Long>getArgument(1)) {
                return 0;
            }
            row = new UserMfa(USER, row.secret(), row.enabledAt(), i.getArgument(1));
            return 1;
        }));
        lenient().when(repository.delete(USER)).thenAnswer(i -> Mono.fromSupplier(() -> {
            row = null;
            return 1;
        }));
        lenient().when(repository.addRecoveryCode(anyInt(), anyString())).thenAnswer(i -> Mono.fromSupplier(
            () -> recoveryCodes.add(i.getArgument(1)) ? 1 : 0));
        lenient().when(repository.useRecoveryCode(anyInt(), anyString())).thenAnswer(i -> Mono.fromSupplier(
            () -> recoveryCodes.remove(i.<String>getArgument(1)) ? 1 : 0));
        lenient().when(repository.deleteRecoveryCodes(USER)).thenAnswer(i -> Mono.fromSupplier(() -> {
            recoveryCodes.clear();
            return 0;
        }));
        lenient().when(redis.hIncrement(anyString(), anyString(), anyLong())).thenAnswer(i -> Mono.fromSupplier(
            () -> counters.merge(i.getArgument(0), 1L, Long::sum)));
        lenient().when(redis.expire(anyString(), any())).thenReturn(Mono.just(true));
        lenient().when(redis.delete(anyString())).thenAnswer(i -> Mono.fromSupplier(
            () -> counters.remove(i.<String>getArgument(0)) != null));
        lenient().when(sessions.endAll(anyInt())).thenReturn(Mono.empty());

        User user = new User();
        user.setId(USER);
        user.setEmail("ann+a@example.com");
        user.setPasswordHash(passwords.encode("right"));
        lenient().when(users.findById(USER)).thenReturn(Mono.just(user));
    }

    /** The code of the app, `later` steps from now. */
    private String code(int later) {
        return Totp.code(cipher.decrypt(USER, row.secret()), System.currentTimeMillis() / 30_000 + later);
    }

    private String wrongCode() {
        for (int number = 0; ; number++) {
            String candidate = String.format("%06d", number);
            if (!List.of(code(-1), code(0), code(1), code(2)).contains(candidate)) {
                return candidate;
            }
        }
    }

    private List<String> turnOn() {
        service.prepare(USER, "right").block();
        // The code before, so the current one is still unused
        return service.enable(USER, code(-1)).block();
    }

    private void assertRefused(Mono<?> action, String message) {
        StepVerifier.create(action).expectErrorMatches(e -> e.getMessage().contains(message)).verify();
    }

    @Test
    void codesMatchTheStandard() {
        // RFC 6238, appendix B, last six digits
        byte[] secret = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
        assertEquals("287082", Totp.code(secret, 59 / 30));
        assertEquals("081804", Totp.code(secret, 1111111109L / 30));
        assertEquals("353130", Totp.code(secret, 20000000000L / 30));
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", Totp.base32(secret));
    }

    @Test
    void itStaysOffUntilACodeProvesTheAppWorks() {
        assertRefused(service.prepare(USER, "wrong"), "password is wrong");
        MfaService.Setup setup = service.prepare(USER, "right").block();
        assertEquals("otpauth://totp/Online%20Auction:ann%2Ba%40example.com?secret=" + setup.secret()
            + "&issuer=Online%20Auction", setup.uri());
        assertFalse(service.isEnabled(USER).block());
        assertRefused(service.enable(USER, wrongCode()), MfaService.WRONG_CODE);
        assertFalse(service.isEnabled(USER).block());

        assertEquals(10, service.enable(USER, code(0)).block().size());
        assertTrue(service.isEnabled(USER).block());
        verify(sessions).endAll(USER);
        assertRefused(service.prepare(USER, "right"), "already on");
    }

    @Test
    void everyCodeWorksOnce() {
        turnOn();
        String code = code(0);
        service.check(USER, code.substring(0, 3) + " " + code.substring(3)).block();
        assertRefused(service.check(USER, code), MfaService.WRONG_CODE);
    }

    @Test
    void recoveryCodesWorkOnceAndAreStoredHashed() {
        List<String> codes = turnOn();
        assertTrue(codes.get(0).matches("([A-Z2-7]{4}-){3}[A-Z2-7]{4}"), codes.get(0));
        assertFalse(recoveryCodes.contains(codes.get(0).replace("-", "")));

        service.check(USER, codes.get(0).toLowerCase()).block();
        assertRefused(service.check(USER, codes.get(0)), MfaService.WRONG_CODE);
        service.check(USER, codes.get(1)).block();
    }

    @Test
    void guessingStopsAfterFiveAttempts() {
        turnOn();
        for (int i = 0; i < 5; i++) {
            assertRefused(service.check(USER, wrongCode()), MfaService.WRONG_CODE);
        }
        assertRefused(service.check(USER, code(0)), "Too many");
    }

    @Test
    void turningItOffNeedsACode() {
        turnOn();
        assertRefused(service.disable(USER, wrongCode()), MfaService.WRONG_CODE);
        assertTrue(service.isEnabled(USER).block());
        service.disable(USER, code(0)).block();
        assertFalse(service.isEnabled(USER).block());
        assertTrue(recoveryCodes.isEmpty());
    }

    @Test
    void aStoredSecretOnlyOpensForItsOwnerAndKey() {
        byte[] secret = {1, 2, 3};
        String stored = cipher.encrypt(USER, secret);
        assertArrayEquals(secret, cipher.decrypt(USER, stored));
        assertNotEquals(stored, cipher.encrypt(USER, secret));
        assertThrows(IllegalStateException.class, () -> cipher.decrypt(8, stored));
        assertThrows(IllegalStateException.class, () -> new SecretCipher("f".repeat(64)).decrypt(USER, stored));
        assertThrows(IllegalArgumentException.class, () -> new SecretCipher("short"));
    }
}
