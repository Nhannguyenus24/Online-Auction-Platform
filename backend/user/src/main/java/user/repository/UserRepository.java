package user.repository;

import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;

import com.auction.entities.database.User;

import reactor.core.publisher.Mono;

@Repository
public interface UserRepository extends R2dbcRepository<User, Integer> {
    
    Mono<User> findByEmail(String email);
    
    Mono<Boolean> existsByEmail(String email);
    
    @Query("SELECT * FROM users WHERE id = :userId")
    Mono<User> findByUserId(Integer userId);

    @Query("SELECT id FROM users WHERE id = :userId FOR UPDATE")
    Mono<Integer> lockById(Integer userId);

    /** Sales of a product from one of the two users to the other, cancelled ones included. */
    @Query("SELECT COUNT(*) FROM orders WHERE product_id = :productId"
        + " AND ((buyer_id = :userA AND seller_id = :userB) OR (buyer_id = :userB AND seller_id = :userA))")
    Mono<Long> countOrdersBetween(Integer userA, Integer userB, Integer productId);

    @Modifying
    @Query("UPDATE users SET positive_reviews = COALESCE(positive_reviews, 0) + 1 WHERE id = :userId")
    Mono<Integer> incrementPositiveReviews(Integer userId);

    @Modifying
    @Query("UPDATE users SET negative_reviews = COALESCE(negative_reviews, 0) + 1 WHERE id = :userId")
    Mono<Integer> incrementNegativeReviews(Integer userId);
    
}
