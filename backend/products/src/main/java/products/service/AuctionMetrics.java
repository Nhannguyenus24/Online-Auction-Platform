package products.service;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.auction.utils.TimeUtils;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import products.repository.OutboxRepository;
import products.repository.ProductRepository;
import reactor.core.publisher.Mono;

/** What the alerts in monitoring/prometheus/alerts.yml look at. */
@Component
public class AuctionMetrics {
    private static final Logger log = LoggerFactory.getLogger(AuctionMetrics.class);
    /** An auction is closed within a second or two; past this, something is wrong. */
    private static final Duration CLOSE_TOLERANCE = Duration.ofSeconds(30);

    private final ProductRepository products;
    private final OutboxRepository outbox;
    private final MeterRegistry registry;
    private final AtomicLong overdueAuctions = new AtomicLong();
    private final AtomicLong oldestEventSeconds = new AtomicLong();

    public AuctionMetrics(ProductRepository products, OutboxRepository outbox, MeterRegistry registry) {
        this.products = products;
        this.outbox = outbox;
        this.registry = registry;
        Gauge.builder("auction.overdue", overdueAuctions, AtomicLong::get)
            .description("Auctions that should have been closed already").register(registry);
        Gauge.builder("outbox.oldest.age", oldestEventSeconds, AtomicLong::get)
            .description("Age of the oldest event the message broker does not have yet").baseUnit("seconds").register(registry);
    }

    /** Measure a bid, waiting for the lock included. */
    public <T> Mono<T> timeBid(Mono<T> bid) {
        return Mono.defer(() -> {
            Timer.Sample sample = Timer.start(registry);
            return bid
                .doOnSuccess(result -> stop(sample, "accepted"))
                // ServiceExceptionUtils refuses a bid with one of these two, everything else is a fault
                .doOnError(e -> stop(sample, e instanceof IllegalArgumentException || e instanceof IllegalStateException
                    ? "refused" : "error"));
        });
    }

    private void stop(Timer.Sample sample, String outcome) {
        sample.stop(Timer.builder("auction.bid").tag("outcome", outcome).publishPercentileHistogram()
            .maximumExpectedValue(Duration.ofSeconds(10)).register(registry));
    }

    @Scheduled(fixedDelayString = "${metrics.interval-ms:15000}")
    void refresh() {
        try {
            overdueAuctions.set(products.countOverdue(TimeUtils.now().minus(CLOSE_TOLERANCE)).block(Duration.ofSeconds(10)));
            oldestEventSeconds.set(outbox.oldestUnpublishedAgeSeconds().block(Duration.ofSeconds(10)));
        } catch (RuntimeException e) {
            log.warn("Could not refresh the auction metrics: {}", e.getMessage());
        }
    }
}
