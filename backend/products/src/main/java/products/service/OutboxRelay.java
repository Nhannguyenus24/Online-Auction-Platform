package products.service;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.transaction.support.DefaultTransactionDefinition;

import com.auction.rabbitmq.services.ReactiveRabbitProducer;

import products.repository.OutboxRepository;
import reactor.core.publisher.Mono;

/**
 * Sends the events in the outbox and marks those the broker confirmed. A crash
 * in between sends an event again, so consumers must skip event ids they know.
 */
@Component
public class OutboxRelay {
    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int BATCH_SIZE = 100;
    private static final int KEEP_DAYS = 7;
    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private final OutboxRepository repository;
    private final ReactiveRabbitProducer producer;
    private final TransactionalOperator transactionalOperator;

    public OutboxRelay(OutboxRepository repository, ReactiveRabbitProducer producer,
                       ReactiveTransactionManager transactionManager) {
        this.repository = repository;
        this.producer = producer;
        // MySQL's default isolation also locks the gaps between rows, which deadlocks relays running in parallel
        DefaultTransactionDefinition readCommitted = new DefaultTransactionDefinition();
        readCommitted.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.transactionalOperator = TransactionalOperator.create(transactionManager, readCommitted);
    }

    @Scheduled(fixedDelayString = "${outbox.relay-interval-ms:1000}")
    void relay() {
        try {
            relayBatch().block(TIMEOUT);
        } catch (RuntimeException e) {
            // Nothing is lost: the events stay unpublished and the next run retries them
            log.error("Could not publish outbox events: {}", e.getMessage());
        }
    }

    /** @return the number of events sent */
    Mono<Integer> relayBatch() {
        // The row locks are held until the broker confirms, so instances never send the same event at once
        return transactionalOperator.transactional(repository.lockUnpublished(BATCH_SIZE)
            .concatMap(event -> producer.publishJson(event.routingKey(), event.eventId(), event.payload())
                .thenReturn(event.id()))
            .collectList()
            .flatMap(ids -> ids.isEmpty() ? Mono.just(0)
                : repository.markPublished(ids).thenReturn(ids.size())));
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1M")
    void deleteOldEvents() {
        repository.deletePublishedOlderThan(KEEP_DAYS).block(TIMEOUT);
    }
}
