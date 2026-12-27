package products.repository;

import java.util.Collection;

import org.springframework.data.annotation.Id;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.relational.core.mapping.Table;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface OutboxRepository extends Repository<OutboxRepository.OutboxEvent, Long> {

    @Table("outbox_events")
    record OutboxEvent(@Id Long id, String eventId, String routingKey, String payload) {}

    @Query("INSERT INTO outbox_events (event_id, routing_key, payload) VALUES (:eventId, :routingKey, :payload)")
    Mono<Void> insert(@Param("eventId") String eventId, @Param("routingKey") String routingKey,
                      @Param("payload") String payload);

    /** Oldest unsent events that no other instance is sending. Call inside a transaction. */
    @Query("""
        SELECT id, event_id, routing_key, payload FROM outbox_events
        WHERE published_at IS NULL ORDER BY id LIMIT :limit
        FOR UPDATE SKIP LOCKED
        """)
    Flux<OutboxEvent> lockUnpublished(@Param("limit") int limit);

    /** Zero if there is nothing to send. */
    @Query("""
        SELECT COALESCE(TIMESTAMPDIFF(SECOND, MIN(created_at), CURRENT_TIMESTAMP(3)), 0)
        FROM outbox_events WHERE published_at IS NULL
        """)
    Mono<Long> oldestUnpublishedAgeSeconds();

    @Query("UPDATE outbox_events SET published_at = CURRENT_TIMESTAMP(3) WHERE id IN (:ids)")
    Mono<Void> markPublished(@Param("ids") Collection<Long> ids);

    @Modifying
    @Query("DELETE FROM outbox_events WHERE published_at < CURRENT_TIMESTAMP - INTERVAL :days DAY LIMIT 5000")
    Mono<Integer> deletePublishedOlderThan(@Param("days") int days);
}
