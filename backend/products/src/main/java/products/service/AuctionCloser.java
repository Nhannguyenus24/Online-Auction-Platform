package products.service;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;

import com.auction.constants.ServiceConstants;
import com.auction.entities.database.Product;
import com.auction.entities.msg.EventType;
import com.auction.entities.msg.RabbitMessage;
import com.auction.entities.record.ImageRowRecord;
import com.auction.rabbitmq.services.ReactiveRabbitProducer;
import com.auction.utils.TimeUtils;

import products.repository.OrderRepository;
import products.repository.ProductRepository;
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
    private final OrderRepository orderRepository;
    private final ReactiveRabbitProducer rabbitProducer;
    private final TransactionalOperator transactionalOperator;

    public AuctionCloser(ProductRepository productRepository, OrderRepository orderRepository,
                         ReactiveRabbitProducer rabbitProducer, TransactionalOperator transactionalOperator) {
        this.productRepository = productRepository;
        this.orderRepository = orderRepository;
        this.rabbitProducer = rabbitProducer;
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
     * Ending the auction and creating the order commit together.
     */
    Mono<Void> close(int productId) {
        Mono<Outcome> settle = productRepository.claimDueAuction(productId, TimeUtils.now())
            .filter(claimed -> claimed == 1)
            .flatMap(claimed -> productRepository.findById(productId))
            .flatMap(product -> productRepository.findWinnerId(productId)
                .flatMap(winnerId -> orderRepository
                    .createOrder(productId, winnerId, product.getSellerId(), product.getCurrentPrice().doubleValue())
                    .thenReturn(new Outcome(product, Optional.of(winnerId))))
                .switchIfEmpty(Mono.fromSupplier(() -> new Outcome(product, Optional.empty()))));

        return transactionalOperator.transactional(settle)
            .doOnNext(outcome -> log.info("Closed auction for product {}, winner: {}", productId,
                outcome.winnerId().map(String::valueOf).orElse("none")))
            .flatMap(this::announce);
    }

    /** Runs after the commit, so a failure here cannot undo or repeat the sale. */
    private Mono<Void> announce(Outcome outcome) {
        Product product = outcome.product();
        if (outcome.winnerId().isEmpty()) {
            return sendNoSaleNotification(product);
        }
        int winnerId = outcome.winnerId().get();
        double price = product.getCurrentPrice().doubleValue();
        return Mono.whenDelayError(
                createConversationForOrder(product, winnerId, price),
                sendAuctionEndedWinnerNotification(product, winnerId, price),
                sendAuctionEndedSellerNotification(product, winnerId, price))
            .onErrorResume(e -> Mono.empty()); // Logged where it happened
    }

    private record Outcome(Product product, Optional<Integer> winnerId) {}

    /**
     * Send notification to winner when auction ends
     */
    private Mono<Void> sendAuctionEndedWinnerNotification(Product product, int winnerId, double winningAmount) {
        log.info("Preparing auction ended notification to winner: userId={}, productId={}, winningAmount={}",
            winnerId, product.getId(), winningAmount);

        Map<String, String> payload = new HashMap<>();
        payload.put("recipientType", "bidder");
        payload.put("userId", String.valueOf(winnerId));
        payload.put("productId", String.valueOf(product.getId()));
        payload.put("productName", product.getTitle());
        payload.put("isWinner", "true");
        payload.put("winningAmount", String.format("%.2f", winningAmount));
        payload.put("yourBidAmount", String.format("%.2f", winningAmount));
        payload.put("auctionEndTime", product.getEndsAt().toString());
        payload.put("totalBids", String.valueOf(product.getBidsCount()));

        RabbitMessage message = RabbitMessage.builder()
            .eventType(EventType.TASK_SEND_MAIL_ENDED_AUCTION)
            .userId(String.valueOf(winnerId))
            .payload(payload)
            .build();
        
        log.info("Sending auction ended notification to winner: userId={}, productId={}",
            winnerId, product.getId());
        
        return rabbitProducer.sendToQueue(ServiceConstants.NOTIFICATION_QUEUE, message)
            .doOnSuccess(v -> log.info("Auction ended notification sent to winner successfully: userId={}, productId={}",
                winnerId, product.getId()))
            .doOnError(e -> log.error("Failed to send auction ended notification to winner: userId={}, productId={}, error={}",
                winnerId, product.getId(), e.getMessage(), e));
    }
    
    /**
     * Send notification to seller when auction ends with a winner
     */
    private Mono<Void> sendAuctionEndedSellerNotification(Product product, int winnerId, double finalPrice) {
        log.info("Preparing auction ended notification to seller: sellerId={}, productId={}, finalPrice={}",
            product.getSellerId(), product.getId(), finalPrice);
            
        Map<String, String> payload = new HashMap<>();
        payload.put("recipientType", "seller");
        payload.put("sellerId", String.valueOf(product.getSellerId()));
        payload.put("productId", String.valueOf(product.getId()));
        payload.put("productName", product.getTitle());
        payload.put("isSold", "true");
        payload.put("finalPrice", String.format("%.2f", finalPrice));
        payload.put("userId", String.valueOf(winnerId));
        payload.put("totalBids", String.valueOf(product.getBidsCount()));
        payload.put("auctionEndTime", String.valueOf(product.getEndsAt()));
        
        RabbitMessage message = RabbitMessage.builder()
            
            .eventType(EventType.TASK_SEND_MAIL_ENDED_AUCTION)
            .userId(String.valueOf(product.getSellerId()))
            .payload(payload)
            .build();
        
        log.info("Sending auction ended notification to seller: sellerId={}, productId={}",
            product.getSellerId(), product.getId());
        
        return rabbitProducer.sendToQueue(ServiceConstants.NOTIFICATION_QUEUE, message)
            .doOnSuccess(v -> log.info("Auction ended notification sent to seller successfully: sellerId={}, productId={}",
                product.getSellerId(), product.getId()))
            .doOnError(e -> log.error("Failed to send auction ended notification to seller: sellerId={}, productId={}, error={}",
                product.getSellerId(), product.getId(), e.getMessage(), e));
    }
    
    /**
     * Send notification to seller when auction ends with no bids
     */
    private Mono<Void> sendNoSaleNotification(Product product) {
        Map<String, String> payload = new HashMap<>();
        payload.put("recipientType", "seller");
        payload.put("sellerId", String.valueOf(product.getSellerId()));
        payload.put("productId", String.valueOf(product.getId()));
        payload.put("productName", product.getTitle());
        payload.put("isSold", "false");
        payload.put("finalPrice", "0.00");
        payload.put("totalBids", "0");
        payload.put("auctionEndTime", product.getEndsAt().toString());
        
        RabbitMessage message = RabbitMessage.builder()
            .eventType(EventType.TASK_SEND_MAIL_ENDED_AUCTION)
            .userId(String.valueOf(product.getSellerId()))
            .payload(payload)
            .build();
        
        log.info("Sending auction ended notification to seller: sellerId={}, productId={}, no bids", 
            product.getSellerId(), product.getId());
        
        return rabbitProducer.sendToQueue(ServiceConstants.NOTIFICATION_QUEUE, message)
            .doOnSuccess(v -> log.info("Auction ended notification sent to seller successfully: sellerId={}, productId={}", 
                product.getSellerId(), product.getId()))
            .doOnError(e -> log.error("Failed to send auction ended notification to seller: sellerId={}, productId={}, error={}", 
                product.getSellerId(), product.getId(), e.getMessage(), e))
            .onErrorResume(e -> Mono.empty()); // Fire and forget
    }

    /**
     * Create conversation for order
     * @param product the product
     * @param buyerId the buyer/bidder ID
     * @param amount the order amount
     * @return Mono<Void>
     */
    Mono<Void> createConversationForOrder(Product product, int buyerId, double amount) {
        log.info("Creating conversation for buyer={}, seller={}, product={}", buyerId, product.getSellerId(), product.getId());
        
        // Get buyer and seller information
        return Mono.zip(
            productRepository.getUserFullName(buyerId).defaultIfEmpty("Buyer"),
            productRepository.getUserFullName(product.getSellerId()).defaultIfEmpty("Seller"),
            productRepository.getProductImages(product.getId())
                .filter(ImageRowRecord::is_primary)
                .map(ImageRowRecord::url)
                .next()
                .defaultIfEmpty(""),
            orderRepository.findOrderIdByProductAndUsers(product.getId(), buyerId, product.getSellerId())
        )
        .flatMap(userInfo -> {
            String buyerName = userInfo.getT1();
            String sellerName = userInfo.getT2();
            String productImage = userInfo.getT3();
            Integer orderId = userInfo.getT4();
            
            return orderRepository.createConversation(
                String.valueOf(orderId),
                String.valueOf(product.getSellerId()),
                sellerName,
                String.valueOf(buyerId),
                buyerName,
                product.getTitle(),
                productImage,
                amount
            );
        })
        .doOnError(e -> log.error("Failed to create conversation for order: {}", e.getMessage(), e))
        .onErrorResume(e -> {
            // Log error but don't fail the order creation
            log.warn("Continuing despite conversation creation failure for order");
            return Mono.empty();
        });
    }
}
