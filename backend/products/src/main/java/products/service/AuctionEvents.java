package products.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.springframework.stereotype.Component;

import com.auction.constants.ServiceConstants;
import com.auction.entities.database.Product;
import com.auction.rabbitmq.config.RabbitTopology;
import com.auction.utils.TimeUtils;

import products.service.PriceCalculator.Standing;
import reactor.core.publisher.Mono;

/**
 * What other services learn about auctions. Call inside the transaction that
 * makes the change, see {@link Outbox}.
 */
@Component
public class AuctionEvents {

    /** Shown to everybody who watches the product: never put a name, a user id or a maximum in here. */
    record PriceChanged(int productId, BigDecimal currentPrice, BigDecimal nextMinBid, int bidsCount, long endsAt,
                        String status) {}

    record OrderCreated(int orderId, int sellerId, String sellerName, int buyerId, String buyerName,
                        String productTitle, String productImage, BigDecimal amount) {}

    private final Outbox outbox;

    AuctionEvents(Outbox outbox) {
        this.outbox = outbox;
    }

    Mono<Void> priceChanged(Product product, Standing standing, int bidsCount, LocalDateTime endsAt) {
        return outbox.event(RabbitTopology.PRICE_CHANGED, new PriceChanged(product.getId(), standing.price(),
            PriceCalculator.minimumBid(standing, product.getStepPrice()), bidsCount, TimeUtils.toEpochSecond(endsAt),
            ServiceConstants.PRODUCT_STATUS_ACTIVE));
    }

    Mono<Void> ended(Product product, BigDecimal finalPrice) {
        return outbox.event(RabbitTopology.PRICE_CHANGED, new PriceChanged(product.getId(), finalPrice, finalPrice,
            product.getBidsCount(), TimeUtils.toEpochSecond(product.getEndsAt()), ServiceConstants.PRODUCT_STATUS_ENDED));
    }

    Mono<Void> orderCreated(OrderCreated order) {
        return outbox.event(RabbitTopology.ORDER_CREATED, order);
    }
}
