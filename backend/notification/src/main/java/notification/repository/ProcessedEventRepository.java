package notification.repository;

import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import com.auction.entities.database.Notification;

import reactor.core.publisher.Mono;

/** Events this service has handled. The outbox can deliver an event more than once. */
public interface ProcessedEventRepository extends Repository<Notification, Integer> {

    @Query("SELECT COUNT(*) FROM processed_events WHERE event_id = :eventId")
    Mono<Long> countByEventId(@Param("eventId") String eventId);

    @Query("INSERT IGNORE INTO processed_events (event_id) VALUES (:eventId)")
    Mono<Void> remember(@Param("eventId") String eventId);

    @Modifying
    @Query("DELETE FROM processed_events WHERE processed_at < CURRENT_TIMESTAMP - INTERVAL :days DAY LIMIT 5000")
    Mono<Integer> deleteOlderThan(@Param("days") int days);
}
