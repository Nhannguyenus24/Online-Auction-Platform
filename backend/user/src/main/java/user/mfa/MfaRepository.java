package user.mfa;

import java.time.LocalDateTime;

import org.springframework.data.annotation.Id;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.relational.core.mapping.Table;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import reactor.core.publisher.Mono;

interface MfaRepository extends Repository<MfaRepository.UserMfa, Integer> {

    @Table("user_mfa")
    record UserMfa(@Id Integer userId, String secret, LocalDateTime enabledAt, Long lastStep) {}

    @Query("SELECT user_id, secret, enabled_at, last_step FROM user_mfa WHERE user_id = :userId")
    Mono<UserMfa> find(@Param("userId") int userId);

    /** Never replaces a secret that is in use, even if it was turned on a moment ago. */
    @Modifying
    @Query("""
        INSERT INTO user_mfa (user_id, secret) VALUES (:userId, :secret)
        ON DUPLICATE KEY UPDATE secret = IF(enabled_at IS NULL, VALUES(secret), secret)
        """)
    Mono<Integer> prepare(@Param("userId") int userId, @Param("secret") String secret);

    /** @return 1 if this call turned it on with exactly the secret that was checked */
    @Modifying
    @Query("""
        UPDATE user_mfa SET enabled_at = :now, last_step = :step
        WHERE user_id = :userId AND enabled_at IS NULL AND secret = :secret
        """)
    Mono<Integer> enable(@Param("userId") int userId, @Param("secret") String secret, @Param("step") long step,
                         @Param("now") LocalDateTime now);

    /** @return 1 for the single caller that may use the code of this step, else 0 */
    @Modifying
    @Query("UPDATE user_mfa SET last_step = :step WHERE user_id = :userId AND last_step < :step")
    Mono<Integer> useStep(@Param("userId") int userId, @Param("step") long step);

    @Modifying
    @Query("DELETE FROM user_mfa WHERE user_id = :userId")
    Mono<Integer> delete(@Param("userId") int userId);

    @Modifying
    @Query("INSERT INTO mfa_recovery_codes (user_id, code_hash) VALUES (:userId, :hash)")
    Mono<Integer> addRecoveryCode(@Param("userId") int userId, @Param("hash") String hash);

    /** @return 1 for the single caller that may use the code, else 0 */
    @Modifying
    @Query("DELETE FROM mfa_recovery_codes WHERE user_id = :userId AND code_hash = :hash")
    Mono<Integer> useRecoveryCode(@Param("userId") int userId, @Param("hash") String hash);

    @Modifying
    @Query("DELETE FROM mfa_recovery_codes WHERE user_id = :userId")
    Mono<Integer> deleteRecoveryCodes(@Param("userId") int userId);
}
