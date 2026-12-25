package user.service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.auction.utils.JwtUtils;
import com.auction.utils.JwtUtils.RefreshClaims;
import com.auction.utils.ServiceExceptionUtils;
import com.auction.utils.TimeUtils;

import reactor.core.publisher.Mono;
import user.repository.RefreshTokenRepository;
import user.repository.RefreshTokenRepository.RefreshToken;

/**
 * Single-use refresh tokens. Each refresh returns a new token of the same family.
 * If a token shows up again after it was used, somebody has a copy, so the whole
 * family stops working and the user has to log in again.
 */
@Service
public class RefreshTokenService {
    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);

    /** Two tabs, or a retry after a lost answer, can send the same token twice. That is not theft. */
    static final Duration REUSE_GRACE = Duration.ofSeconds(30);

    private final RefreshTokenRepository tokens;
    private final JwtUtils jwtUtils;
    private final Duration lifetime;

    public RefreshTokenService(RefreshTokenRepository tokens, JwtUtils jwtUtils,
                               @Value("${jwt.refresh-token-expiration-ms:604800000}") long lifetimeMs) {
        this.tokens = tokens;
        this.jwtUtils = jwtUtils;
        this.lifetime = Duration.ofMillis(lifetimeMs);
    }

    public record Renewed(int userId, String refreshToken, boolean mfa) {}

    /**
     * Start a session: the first token of a new family.
     * @param mfa whether the login needed a second step, remembered for the whole session
     */
    public Mono<String> start(int userId, boolean mfa) {
        return issue(userId, UUID.randomUUID().toString(), mfa);
    }

    /** Exchange a token for the next one. Any token that may not be used gives the same error. */
    public Mono<Renewed> renew(String refreshToken) {
        RefreshClaims claims;
        try {
            claims = jwtUtils.validateRefreshToken(refreshToken);
        } catch (RuntimeException e) {
            return ServiceExceptionUtils.invalidRefreshToken();
        }
        LocalDateTime now = TimeUtils.now();
        return tokens.markUsed(claims.tokenId(), now)
            .flatMap(marked -> tokens.findToken(claims.tokenId())
                .flatMap(token -> marked == 1 || usedJustNow(token, now)
                    ? issue(token.userId(), token.familyId(), token.mfa())
                        .map(next -> new Renewed(token.userId(), next, token.mfa()))
                    : reject(token, now)))
            .switchIfEmpty(ServiceExceptionUtils.invalidRefreshToken());
    }

    /** End the session a token belongs to. A token that is already useless is not an error. */
    public Mono<Void> end(String refreshToken) {
        RefreshClaims claims;
        try {
            claims = jwtUtils.validateRefreshToken(refreshToken);
        } catch (RuntimeException e) {
            return Mono.empty();
        }
        return tokens.findToken(claims.tokenId())
            .flatMap(token -> tokens.revokeFamily(token.familyId(), TimeUtils.now()))
            .then();
    }

    /** End every session of a user, after their password changed. */
    public Mono<Void> endAll(int userId) {
        return tokens.revokeUser(userId, TimeUtils.now()).then();
    }

    @Scheduled(fixedDelayString = "PT6H", initialDelayString = "PT1M")
    void deleteExpired() {
        tokens.deleteExpired(TimeUtils.now()).block(Duration.ofSeconds(30));
    }

    private static boolean usedJustNow(RefreshToken token, LocalDateTime now) {
        return token.revokedAt() == null && token.usedAt() != null
            && token.usedAt().isAfter(now.minus(REUSE_GRACE));
    }

    private Mono<Renewed> reject(RefreshToken token, LocalDateTime now) {
        if (token.revokedAt() == null) {
            log.warn("A used refresh token was sent again, ending the session [userId={}, family={}]",
                token.userId(), token.familyId());
        }
        return tokens.revokeFamily(token.familyId(), now).then(ServiceExceptionUtils.invalidRefreshToken());
    }

    private Mono<String> issue(int userId, String familyId, boolean mfa) {
        String id = UUID.randomUUID().toString();
        return tokens.insert(id, familyId, userId, TimeUtils.now().plus(lifetime), mfa)
            .then(Mono.fromSupplier(() -> jwtUtils.generateRefreshToken(userId, id)));
    }
}
