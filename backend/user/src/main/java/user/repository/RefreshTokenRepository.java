package user.repository;

import java.time.LocalDateTime;

import org.springframework.data.annotation.Id;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.relational.core.mapping.Table;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import reactor.core.publisher.Mono;

public interface RefreshTokenRepository extends Repository<RefreshTokenRepository.RefreshToken, String> {

    @Table("refresh_tokens")
    record RefreshToken(@Id String id, String familyId, Integer userId, LocalDateTime expiresAt,
                        LocalDateTime usedAt, LocalDateTime revokedAt, Boolean mfa) {}

    @Modifying
    @Query("""
        INSERT INTO refresh_tokens (id, family_id, user_id, expires_at, mfa)
        VALUES (:id, :familyId, :userId, :expiresAt, :mfa)
        """)
    Mono<Integer> insert(@Param("id") String id, @Param("familyId") String familyId,
                         @Param("userId") int userId, @Param("expiresAt") LocalDateTime expiresAt,
                         @Param("mfa") boolean mfa);

    @Query("SELECT id, family_id, user_id, expires_at, used_at, revoked_at, mfa FROM refresh_tokens WHERE id = :id")
    Mono<RefreshToken> findToken(@Param("id") String id);

    /** @return 1 for the single caller that may exchange the token, else 0 */
    @Modifying
    @Query("UPDATE refresh_tokens SET used_at = :now WHERE id = :id AND used_at IS NULL AND revoked_at IS NULL")
    Mono<Integer> markUsed(@Param("id") String id, @Param("now") LocalDateTime now);

    @Modifying
    @Query("UPDATE refresh_tokens SET revoked_at = :now WHERE family_id = :familyId AND revoked_at IS NULL")
    Mono<Integer> revokeFamily(@Param("familyId") String familyId, @Param("now") LocalDateTime now);

    @Modifying
    @Query("UPDATE refresh_tokens SET revoked_at = :now WHERE user_id = :userId AND revoked_at IS NULL")
    Mono<Integer> revokeUser(@Param("userId") int userId, @Param("now") LocalDateTime now);

    @Modifying
    @Query("DELETE FROM refresh_tokens WHERE expires_at < :now LIMIT 10000")
    Mono<Integer> deleteExpired(@Param("now") LocalDateTime now);
}
