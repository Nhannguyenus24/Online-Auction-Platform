package products.service;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;

import com.auction.utils.TimeUtils;

import products.repository.ProductRepository;
import products.repository.ProxyBidRepository;
import reactor.core.publisher.Mono;

/**
 * Closes auctions whose end time has passed.
 *
 * The database is the schedule: every instance polls for due auctions and
 * claims each one with a conditional update. Nothing is lost on a restart, an
 * extended auction is never closed early, and an auction is closed only once
 * however many instances are running.
 */
@Service
public class AuctionCloser {
    private static final Logger log = LoggerFactory.getLogger(AuctionCloser.class);
    private static final int BATCH_SIZE = 50;
    private static final Duration BATCH_TIMEOUT = Duration.ofMinutes(1);

    private final ProductRepository productRepository;
    private final ProxyBidRepository proxyBidRepository;
    private final OrderPlacer orderPlacer;
    private final AuctionMails mails;
    private final AuctionEvents events;
    private final TransactionalOperator transactionalOperator;

    public AuctionCloser(ProductRepository productRepository, ProxyBidRepository proxyBidRepository,
                         OrderPlacer orderPlacer, AuctionMails mails, AuctionEvents events,
                         TransactionalOperator transactionalOperator) {
        this.productRepository = productRepository;
        this.proxyBidRepository = proxyBidRepository;
        this.orderPlacer = orderPlacer;
        this.mails = mails;
        this.events = events;
        this.transactionalOperator = transactionalOperator;
    }

    @Scheduled(fixedDelayString = "${auction.close-interval-ms:1000}")
    void closeDueAuctions() {
        productRepository.findDueAuctionIds(TimeUtils.now(), BATCH_SIZE)
            // One failing auction must not hold up the others; it is retried on the next poll.
            .concatMap(productId -> close(productId)
                .onErrorResume(e -> {
                    log.error("Failed to close auction for product {}: {}", productId, e.getMessage(), e);
                    return Mono.empty();
                }))
            .then()
            .block(BATCH_TIMEOUT);
    }

    /**
     * Close one auction if it is still active and due; otherwise do nothing.
     * Ending it, creating the order and recording the emails commit together, so
     * a crash at any point leaves the auction either untouched or fully settled.
     */
    Mono<Void> close(int productId) {
        Mono<String> settle = productRepository.claimDueAuction(productId, TimeUtils.now())
            .filter(claimed -> claimed == 1)
            .flatMap(claimed -> productRepository.findById(productId))
            .flatMap(product -> events.ended(product, product.getCurrentPrice()).thenReturn(product))
            .flatMap(product -> proxyBidRepository.findRanking(productId, 1).next()
                .map(ProxyBidRepository.RankedBidder::bidderId)
                .flatMap(winnerId -> orderPlacer.place(product, winnerId, product.getCurrentPrice())
                    .flatMap(orderId -> mails.sold(product, winnerId)
                        .thenReturn("winner " + winnerId + ", order " + orderId)))
                .switchIfEmpty(Mono.defer(() -> mails.notSold(product).thenReturn("no winner"))));

        return transactionalOperator.transactional(settle)
            .doOnNext(outcome -> log.info("Closed auction for product {}: {}", productId, outcome))
            .then();
    }
}
