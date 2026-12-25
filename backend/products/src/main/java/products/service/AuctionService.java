package products.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.auction.constants.ServiceConstants;
import com.auction.entities.database.Product;
import com.auction.entities.database.User;
import com.auction.utils.ServiceExceptionUtils;
import com.auction.utils.TimeUtils;

import products.repository.ProductRepository;
import products.repository.ProxyBidRepository;
import products.repository.SellerRepository;
import products.service.PriceCalculator.ProxyBid;
import products.service.PriceCalculator.Standing;
import reactor.core.publisher.Mono;

/**
 * Everything that changes the price or the leader of a running auction. Each
 * operation is one MySQL transaction that first locks the product row, so
 * operations on the same product run one after another. Nothing in here talks to
 * Redis or RabbitMQ: emails go through the outbox in the same transaction.
 */
@Service
public class AuctionService {
    private static final Logger log = LoggerFactory.getLogger(AuctionService.class);
    private static final int RIVALS_NEEDED = 2;

    private final ProductRepository productRepository;
    private final ProxyBidRepository proxyBidRepository;
    private final SellerRepository sellerRepository;
    private final OrderPlacer orderPlacer;
    private final AuctionMails mails;
    private final AuctionEvents events;
    private final BigDecimal maxBidAmount;
    private final BigDecimal confirmMultiple;

    public AuctionService(ProductRepository productRepository, ProxyBidRepository proxyBidRepository,
                          SellerRepository sellerRepository, OrderPlacer orderPlacer, AuctionMails mails,
                          AuctionEvents events,
                          @Value("${auction.max-bid-amount:1000000000}") BigDecimal maxBidAmount,
                          @Value("${auction.confirm-multiple:10}") BigDecimal confirmMultiple) {
        this.productRepository = productRepository;
        this.proxyBidRepository = proxyBidRepository;
        this.sellerRepository = sellerRepository;
        this.orderPlacer = orderPlacer;
        this.mails = mails;
        this.events = events;
        this.maxBidAmount = maxBidAmount;
        this.confirmMultiple = confirmMultiple;
    }

    /**
     * @param amount         the most the bidder is willing to pay; kept secret
     * @param idempotencyKey identifies the request, so sending it again does not bid again; blank for none
     * @param confirmed      the bidder has confirmed an unusually high amount
     */
    public record BidRequest(int productId, int bidderId, BigDecimal amount, String idempotencyKey, boolean confirmed) {}

    public record PlaceBidResult(int bidId, BigDecimal currentPrice, BigDecimal nextMinBid, long createdAt,
                                 boolean isHighestBidder) {}

    public record BuyNowResult(int orderId, BigDecimal price, long createdAt) {}

    /** The amount is plausible but unusually high; the same bid is accepted once confirmed. */
    public static class ConfirmationRequiredException extends IllegalArgumentException {
        ConfirmationRequiredException() {
            super(ServiceConstants.ERROR_BID_NEEDS_CONFIRMATION);
        }
    }

    @Transactional(timeout = ServiceConstants.PLACE_BID_TIMEOUT_SECONDS)
    public Mono<PlaceBidResult> placeBid(BidRequest request) {
        BigDecimal amount = request.amount();
        if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
            return ServiceExceptionUtils.customError(ServiceConstants.ERROR_INVALID_BID_AMOUNT);
        }
        if (amount.compareTo(maxBidAmount) > 0) {
            return ServiceExceptionUtils.customError(
                String.format(ServiceConstants.ERROR_BID_TOO_HIGH, maxBidAmount.toPlainString()));
        }

        return lock(request.productId())
            .flatMap(product -> repeatedRequest(product, request)
                .switchIfEmpty(Mono.defer(() -> acceptBid(product, request))))
            .doOnSuccess(result -> log.info("Bid placed: product={}, user={}, bid={}",
                request.productId(), request.bidderId(), result.bidId()))
            .doOnError(e -> log.warn("Bid refused: product={}, user={}, reason={}",
                request.productId(), request.bidderId(), e.getMessage()));
    }

    /** The outcome of the bid this request already placed, or empty if it is new. */
    private Mono<PlaceBidResult> repeatedRequest(Product product, BidRequest request) {
        if (request.idempotencyKey() == null || request.idempotencyKey().isBlank()) {
            return Mono.empty();
        }
        return proxyBidRepository.findByRequest(request.bidderId(), request.idempotencyKey())
            .flatMap(bid -> {
                if (!bid.getProductId().equals(product.getId()) || bid.getAmount().compareTo(request.amount()) != 0) {
                    return ServiceExceptionUtils.customError(ServiceConstants.ERROR_BID_KEY_REUSED);
                }
                // Where the bidder stands now, which is what they want to know when they retry
                return Mono.just(result(bid.getId(), request.bidderId(), standingOf(product), product));
            });
    }

    private Mono<PlaceBidResult> acceptBid(Product product, BidRequest request) {
        int bidderId = request.bidderId();
        Standing before = standingOf(product);
        LocalDateTime now = TimeUtils.now();

        return requireOpen(product, now)
            .then(Mono.defer(() -> requireEligible(product, bidderId)))
            .then(Mono.defer(() -> requireAcceptableAmount(product, before, request)))
            .then(Mono.defer(() -> ranking(product.getId())))
            .flatMap(ranking -> {
                List<ProxyBid> rivals = ranking.stream().filter(rival -> rival.bidderId() != bidderId).toList();
                Standing after = PriceCalculator.afterBid(before, product.getStepPrice(), bidderId,
                    request.amount(), rivals);
                LocalDateTime endsAt = extendedEnd(product, now);

                return proxyBidRepository.insertBid(product.getId(), bidderId, request.amount(), after.price(),
                        request.idempotencyKey() == null ? "" : request.idempotencyKey())
                    .then(proxyBidRepository.lastInsertId())
                    .flatMap(bidId -> proxyBidRepository
                        .saveMaximum(product.getId(), bidderId, request.amount(), bidId)
                        .then(proxyBidRepository.updateStanding(product.getId(), after.price(), after.leaderId(), endsAt, 1))
                        .then(events.priceChanged(product, after, product.getBidsCount() + 1, endsAt))
                        .then(notifyOutbid(product, before, after, ranking, endsAt))
                        .thenReturn(result(bidId, bidderId, after, product)));
            });
    }

    /** Buy at the fixed price, which ends the auction. */
    @Transactional(timeout = ServiceConstants.BUY_NOW_TIMEOUT_SECONDS)
    public Mono<BuyNowResult> buyNow(int productId, int userId) {
        return lock(productId)
            .flatMap(product -> requireOpen(product, TimeUtils.now())
                .then(Mono.defer(() -> {
                    if (product.getBuyNowPrice() == null || product.getBuyNowPrice().signum() <= 0) {
                        return ServiceExceptionUtils.<Void>buyNowNotAvailable();
                    }
                    return requireEligible(product, userId);
                }))
                .then(Mono.defer(() -> productRepository.updateStatus(productId, ServiceConstants.PRODUCT_STATUS_ENDED)))
                .then(Mono.defer(() -> proxyBidRepository.updateStanding(productId, product.getBuyNowPrice(), userId,
                    product.getEndsAt(), 0)))
                .then(Mono.defer(() -> events.ended(product, product.getBuyNowPrice())))
                .then(Mono.defer(() -> orderPlacer.place(product, userId, product.getBuyNowPrice())))
                .flatMap(orderId -> mails.boughtNow(product, userId)
                    .thenReturn(new BuyNowResult(orderId, product.getBuyNowPrice(), epochSecond()))))
            .doOnSuccess(result -> log.info("Bought now: product={}, user={}, order={}",
                productId, userId, result.orderId()))
            .doOnError(e -> log.warn("Buy now refused: product={}, user={}, reason={}",
                productId, userId, e.getMessage()));
    }

    /** Ban a bidder from a product, withdraw their bid and work out the price without them. */
    @Transactional
    public Mono<Void> banBidder(int productId, int sellerId, int bidderId, String reason) {
        return lock(productId)
            .filter(product -> product.getSellerId() == sellerId)
            .switchIfEmpty(ServiceExceptionUtils.customError(ServiceConstants.ERROR_PRODUCT_OWNER_MISMATCH))
            .flatMap(product -> sellerRepository.countProductBan(productId, bidderId)
                .flatMap(bans -> bans > 0
                    ? ServiceExceptionUtils.<Integer>bidderAlreadyBanned()
                    : sellerRepository.insertProductBan(productId, bidderId, reason))
                .then(Mono.defer(() -> withdraw(product, bidderId)))
                .then(Mono.defer(() -> mails.banned(product, bidderId, reason))))
            .doOnSuccess(done -> log.info("Seller {} banned bidder {} from product {}", sellerId, bidderId, productId));
    }

    private Mono<Void> withdraw(Product product, int bidderId) {
        // A finished auction keeps its result; the ban then only documents the seller's decision
        if (!ServiceConstants.PRODUCT_STATUS_ACTIVE.equals(product.getStatus())
                || !TimeUtils.now().isBefore(product.getEndsAt())) {
            return Mono.empty();
        }
        return proxyBidRepository.deleteMaximum(product.getId(), bidderId)
            .then(Mono.defer(() -> ranking(product.getId())))
            .flatMap(remaining -> {
                Standing after = PriceCalculator.afterRemoval(standingOf(product), product.getStartingPrice(),
                    product.getStepPrice(), remaining);
                return proxyBidRepository.updateStanding(product.getId(), after.price(), after.leaderId(),
                        product.getEndsAt(), 0)
                    .then(events.priceChanged(product, after, product.getBidsCount(), product.getEndsAt()));
            });
    }

    private Mono<Product> lock(int productId) {
        return productRepository.findByIdForUpdate(productId)
            .switchIfEmpty(ServiceExceptionUtils.productNotFound(productId));
    }

    private Mono<List<ProxyBid>> ranking(int productId) {
        return proxyBidRepository.findRanking(productId, RIVALS_NEEDED + 1)
            .map(row -> new ProxyBid(row.bidderId(), row.maxAmount()))
            .collectList();
    }

    private static Standing standingOf(Product product) {
        return new Standing(product.getHighestBidderId(), product.getCurrentPrice());
    }

    private static Mono<Void> requireOpen(Product product, LocalDateTime now) {
        if (!ServiceConstants.PRODUCT_STATUS_ACTIVE.equals(product.getStatus())) {
            return ServiceExceptionUtils.productNotActive();
        }
        if (now.isBefore(product.getStartsAt())) {
            return ServiceExceptionUtils.auctionNotStarted();
        }
        if (!now.isBefore(product.getEndsAt())) {
            return ServiceExceptionUtils.auctionHasEnded();
        }
        return Mono.empty();
    }

    /** Not the seller, not banned from this product by the seller, and with a good enough rating. */
    private Mono<Void> requireEligible(Product product, int userId) {
        if (product.getSellerId() == userId) {
            return ServiceExceptionUtils.customError(ServiceConstants.ERROR_SELLER_CANNOT_BID);
        }
        return productRepository.getBannedUserIds(product.getId())
            .any(bannedId -> bannedId == userId)
            .flatMap(banned -> banned
                ? ServiceExceptionUtils.<User>customError(ServiceConstants.ERROR_BIDDER_BANNED)
                : productRepository.findUserById(userId).switchIfEmpty(ServiceExceptionUtils.userNotFound(userId)))
            .flatMap(user -> {
                int positive = user.getPositiveReviews();
                int total = positive + user.getNegativeReviews();
                return total > 0 && (double) positive / total < ServiceConstants.MIN_BIDDER_RATING
                    ? ServiceExceptionUtils.<Void>userRatingTooLow()
                    : Mono.<Void>empty();
            });
    }

    private Mono<Void> requireAcceptableAmount(Product product, Standing current, BidRequest request) {
        BigDecimal minimum = PriceCalculator.minimumBid(current, product.getStepPrice());
        Mono<Void> highEnough;
        if (Integer.valueOf(request.bidderId()).equals(current.leaderId())) {
            highEnough = proxyBidRepository.findMaximum(product.getId(), request.bidderId())
                .flatMap(ownMaximum -> request.amount().compareTo(ownMaximum) > 0
                    ? Mono.<Void>empty()
                    : ServiceExceptionUtils.<Void>customError(
                        String.format(ServiceConstants.ERROR_BID_NOT_RAISED, ownMaximum.toPlainString())));
        } else {
            highEnough = request.amount().compareTo(minimum) >= 0
                ? Mono.empty()
                : ServiceExceptionUtils.bidTooLow(minimum);
        }
        // Most likely one zero too many
        boolean suspicious = request.amount().compareTo(minimum.multiply(confirmMultiple)) > 0;
        return highEnough.then(suspicious && !request.confirmed()
            ? Mono.error(ConfirmationRequiredException::new)
            : Mono.empty());
    }

    private static LocalDateTime extendedEnd(Product product, LocalDateTime now) {
        if (!Boolean.TRUE.equals(product.getIsAutoExtend())) {
            return product.getEndsAt();
        }
        Duration window = Duration.ofSeconds(product.getAutoExtendSeconds());
        return Duration.between(now, product.getEndsAt()).compareTo(window) < 0
            ? now.plus(window)
            : product.getEndsAt();
    }

    private Mono<Void> notifyOutbid(Product product, Standing before, Standing after, List<ProxyBid> rankingBefore,
                                    LocalDateTime endsAt) {
        Optional<ProxyBid> dethroned = rankingBefore.stream()
            .filter(bid -> Integer.valueOf(bid.bidderId()).equals(before.leaderId()))
            .filter(bid -> !Integer.valueOf(bid.bidderId()).equals(after.leaderId()))
            .findFirst();
        return dethroned.isEmpty() ? Mono.empty()
            : mails.outbid(product, dethroned.get().bidderId(), dethroned.get().maxAmount(), after.price(), endsAt);
    }

    private static PlaceBidResult result(int bidId, int bidderId, Standing standing, Product product) {
        return new PlaceBidResult(bidId, standing.price(),
            PriceCalculator.minimumBid(standing, product.getStepPrice()), epochSecond(),
            Integer.valueOf(bidderId).equals(standing.leaderId()));
    }

    private static long epochSecond() {
        return System.currentTimeMillis() / 1000;
    }
}
