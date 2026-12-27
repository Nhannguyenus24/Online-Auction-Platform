package products.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.auction.entities.database.Product;
import com.auction.entities.msg.EventType;
import com.auction.utils.TimeUtils;

import reactor.core.publisher.Mono;

/**
 * The emails auctions cause. The payload keys are read by the notification
 * service. Never put another bidder's maximum in here, only the public price.
 */
@Component
public class AuctionMails {
    private final Outbox outbox;

    public AuctionMails(Outbox outbox) {
        this.outbox = outbox;
    }

    /** Tell the previous leader that someone else leads now. */
    Mono<Void> outbid(Product product, int userId, BigDecimal ownMaximum, BigDecimal newPrice, LocalDateTime endsAt) {
        LocalDateTime now = TimeUtils.now();
        Map<String, String> payload = about(product, "bidder", userId);
        payload.put("yourBidAmount", money(ownMaximum));
        payload.put("newHighestBid", money(newPrice));
        payload.put("bidDifference", money(newPrice.subtract(ownMaximum).max(BigDecimal.ZERO)));
        payload.put("outbidTime", now.toString());
        payload.put("auctionEndTime", endsAt.toString());
        payload.put("timeRemaining", Duration.between(now, endsAt).toString());
        return outbox.mail(EventType.TASK_SEND_MAIL_OUTBID, userId, payload);
    }

    /** Tell the winner and the seller that the auction ended with a sale. */
    Mono<Void> sold(Product product, int winnerId) {
        String price = money(product.getCurrentPrice());

        Map<String, String> toWinner = about(product, "bidder", winnerId);
        toWinner.put("isWinner", "true");
        toWinner.put("winningAmount", price);
        toWinner.put("yourBidAmount", price);
        toWinner.put("totalBids", String.valueOf(product.getBidsCount()));

        Map<String, String> toSeller = about(product, "seller", winnerId);
        toSeller.put("isSold", "true");
        toSeller.put("finalPrice", price);
        toSeller.put("totalBids", String.valueOf(product.getBidsCount()));

        return outbox.mail(EventType.TASK_SEND_MAIL_ENDED_AUCTION, winnerId, toWinner)
            .then(outbox.mail(EventType.TASK_SEND_MAIL_ENDED_AUCTION, product.getSellerId(), toSeller));
    }

    /** Tell the seller that the auction ended without a valid bid. */
    Mono<Void> notSold(Product product) {
        Map<String, String> payload = about(product, "seller", product.getSellerId());
        payload.put("isSold", "false");
        payload.put("finalPrice", money(BigDecimal.ZERO));
        payload.put("totalBids", String.valueOf(product.getBidsCount()));
        return outbox.mail(EventType.TASK_SEND_MAIL_ENDED_AUCTION, product.getSellerId(), payload);
    }

    /** Tell the buyer and the seller about a buy-now purchase. */
    Mono<Void> boughtNow(Product product, int buyerId) {
        return outbox.mail(EventType.TASK_SEND_MAIL_SUCCESS_BID, buyerId, purchase(product, "buyer", buyerId))
            .then(outbox.mail(EventType.TASK_SEND_MAIL_SUCCESS_BID, product.getSellerId(),
                purchase(product, "seller", buyerId)));
    }

    Mono<Void> banned(Product product, int userId, String reason) {
        Map<String, String> payload = about(product, "bidder", userId);
        payload.put("reason", reason);
        payload.put("banTime", TimeUtils.now().toString());
        return outbox.mail(EventType.TASK_SEND_MAIL_PRODUCT_BANNED_USER, userId, payload);
    }

    Mono<Void> descriptionChanged(Product product, int userId, String addition) {
        Map<String, String> payload = about(product, "bidder", userId);
        payload.put("newDescription", addition);
        payload.put("changeTime", TimeUtils.now().toString());
        return outbox.mail(EventType.TASK_SEND_MAIL_CHANGE_DESCRIPTION, userId, payload);
    }

    private static Map<String, String> purchase(Product product, String recipientType, int buyerId) {
        Map<String, String> payload = about(product, recipientType, buyerId);
        payload.put("purchaseType", "buy_now");
        payload.put("bidAmount", money(product.getBuyNowPrice()));
        payload.put("bidTime", TimeUtils.now().toString());
        return payload;
    }

    private static Map<String, String> about(Product product, String recipientType, int userId) {
        Map<String, String> payload = new HashMap<>();
        payload.put("recipientType", recipientType);
        payload.put("userId", String.valueOf(userId));
        payload.put("sellerId", String.valueOf(product.getSellerId()));
        payload.put("productId", String.valueOf(product.getId()));
        payload.put("productName", product.getTitle());
        payload.put("auctionEndTime", product.getEndsAt().toString());
        return payload;
    }

    private static String money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
