package notification.repository;

import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.Repository;

import com.auction.entities.database.User;

import reactor.core.publisher.Mono;

public interface UserRepository extends Repository<User, Integer> {

    /** Who to write to. The account of this service cannot read the other columns. */
    @Query("SELECT id, email, full_name FROM users WHERE id = :userId")
    Mono<User> findById(Integer userId);
}
