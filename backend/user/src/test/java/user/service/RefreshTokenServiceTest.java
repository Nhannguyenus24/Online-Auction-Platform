package user.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.auction.constants.ServiceConstants;
import com.auction.utils.JwtUtils;
import com.auction.utils.TimeUtils;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import user.repository.RefreshTokenRepository;
import user.repository.RefreshTokenRepository.RefreshToken;

class RefreshTokenServiceTest {
    private static final int USER = 7;

    private final Map<String, RefreshToken> rows = new HashMap<>();
    private final RefreshTokenRepository repository = mock(RefreshTokenRepository.class);
    private final JwtUtils jwt = new JwtUtils("test-secret-key-minimum-32-characters-long", 900_000, 900_000);
    private final RefreshTokenService service = new RefreshTokenService(repository, jwt, 900_000);

    @BeforeEach
    void inMemoryTable() {
        lenient().when(repository.insert(anyString(), anyString(), anyInt(), any(), anyBoolean())).thenAnswer(i -> Mono.fromSupplier(() -> {
            rows.put(i.getArgument(0), new RefreshToken(i.getArgument(0), i.getArgument(1), i.getArgument(2),
                i.getArgument(3), null, null, i.getArgument(4)));
            return 1;
        }));
        lenient().when(repository.findToken(anyString())).thenAnswer(i -> Mono.justOrEmpty(rows.get(i.<String>getArgument(0))));
        lenient().when(repository.markUsed(anyString(), any())).thenAnswer(i -> Mono.fromSupplier(() -> {
            RefreshToken t = rows.get(i.<String>getArgument(0));
            if (t == null || t.usedAt() != null || t.revokedAt() != null) {
                return 0;
            }
            use(t, i.getArgument(1));
            return 1;
        }));
        lenient().when(repository.revokeFamily(anyString(), any())).thenAnswer(i -> Mono.fromSupplier(
            () -> revoke(t -> t.familyId().equals(i.getArgument(0)))));
        lenient().when(repository.revokeUser(anyInt(), any())).thenAnswer(i -> Mono.fromSupplier(
            () -> revoke(t -> t.userId().equals(i.getArgument(0)))));
    }

    private void use(RefreshToken t, LocalDateTime at) {
        rows.put(t.id(), new RefreshToken(t.id(), t.familyId(), t.userId(), t.expiresAt(), at, t.revokedAt(), t.mfa()));
    }

    private int revoke(java.util.function.Predicate<RefreshToken> which) {
        rows.replaceAll((id, t) -> which.test(t) && t.revokedAt() == null
            ? new RefreshToken(id, t.familyId(), t.userId(), t.expiresAt(), t.usedAt(), TimeUtils.now(), t.mfa()) : t);
        return 1;
    }

    private String renew(String token) {
        return service.renew(token).block().refreshToken();
    }

    private void assertRefused(String token) {
        StepVerifier.create(service.renew(token)).expectErrorMessage(ServiceConstants.ERROR_INVALID_REFRESH_TOKEN).verify();
    }

    @Test
    void everyRefreshReturnsANewToken() {
        String first = service.start(USER, true).block();
        RefreshTokenService.Renewed second = service.renew(first).block();
        assertEquals(USER, second.userId());
        assertNotEquals(first, second.refreshToken());
        assertTrue(service.renew(second.refreshToken()).block().mfa(), "the session forgot its second step");
        assertEquals(1, rows.values().stream().map(RefreshToken::familyId).distinct().count());
    }

    @Test
    void reusingAnOldTokenEndsTheSessionButNoOther() {
        String stolen = service.start(USER, false).block();
        String otherDevice = service.start(USER, false).block();
        String current = renew(stolen);
        use(rows.get(jwt.validateRefreshToken(stolen).tokenId()), TimeUtils.now().minusMinutes(1));

        assertRefused(stolen);
        assertRefused(current);
        renew(otherDevice);
    }

    @Test
    void twoTabsRefreshingTogetherBothStayLoggedIn() {
        String shared = service.start(USER, false).block();
        String tabA = renew(shared);
        String tabB = renew(shared);
        renew(tabA);
        renew(tabB);
    }

    @Test
    void logoutEndsOneSessionAndAPasswordChangeEndsAll() {
        String phone = service.start(USER, false).block();
        String laptop = service.start(USER, false).block();
        service.end(phone).block();
        assertRefused(phone);
        String renewed = renew(laptop);
        service.endAll(USER).block();
        assertRefused(renewed);
        service.end("garbage").block(); // not an error
    }

    @Test
    void unknownAndForgedTokensAreRefused() {
        assertRefused(jwt.generateRefreshToken(USER, "never-issued"));
        assertRefused(jwt.generateAccessToken(USER, "a@b.co", "admin"));
        assertRefused("garbage");
    }
}
