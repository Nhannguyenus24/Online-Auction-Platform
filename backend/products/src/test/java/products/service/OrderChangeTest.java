package products.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.auction.utils.TimeUtils;

import products.AuctionIntegrationTest;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

class OrderChangeTest extends AuctionIntegrationTest {
    private static final int ORDER = 1, BUYER = FIRST_BIDDER;

    @Autowired SellerService sellers;
    @Autowired BidderService bidders;

    private void order() {
        db.update("DELETE FROM orders");
        db.update("DELETE FROM products");
        product(1, 3600);
        db.update("INSERT INTO orders (id, product_id, buyer_id, seller_id, amount, status) VALUES (?, 1, ?, ?, 1, 'pending')",
            ORDER, BUYER, SELLER);
    }

    private Mono<?> pay() {
        return bidders.updateOrderPaymentIntent(ORDER, BUYER, "pi_1", "pending", "");
    }

    private String order(String column) {
        return db.queryForObject("SELECT " + column + " FROM orders WHERE id = " + ORDER, String.class);
    }

    @Test
    void aCancelledOrderCannotBePaid() {
        order();
        sellers.updateOrderStatus(SELLER, ORDER, "cancelled").block();
        assertThrows(IllegalStateException.class, () -> pay().block());
    }

    @Test
    void aPaidOrderCannotBeCancelledOrPaidAgain() {
        order();
        pay().block();
        bidders.confirmPayment(ORDER, BUYER, "pi_1").block();
        assertThrows(IllegalStateException.class, () -> sellers.updateOrderStatus(SELLER, ORDER, "cancelled").block());
        assertThrows(IllegalStateException.class, () -> pay().block());
        assertEquals("completed", order("payment_status"));
        assertEquals("pending", order("status"));
    }

    @Test
    void payingAndCancellingAtOnceLoseNoPayment() {
        for (int round = 0; round < 20; round++) {
            order();
            pay().block();
            Mono<Integer> paid = attempt(bidders.confirmPayment(ORDER, BUYER, "pi_1"));
            Mono<Integer> cancelled = attempt(sellers.updateOrderStatus(SELLER, ORDER, "cancelled"));
            var done = Mono.zip(paid, cancelled).block();
            // Money that arrives is always recorded; a paid order is never cancelled after that
            assertEquals(1, done.getT1());
            assertEquals("completed", order("payment_status"));
            assertEquals(done.getT2() == 1 ? "cancelled" : "pending", order("status"));
        }
    }

    private static Mono<Integer> attempt(Mono<?> change) {
        return change.map(ok -> 1).onErrorReturn(IllegalStateException.class, 0).subscribeOn(Schedulers.boundedElastic());
    }

    @Test
    void onlyTheSellerOfTheProductAnswersItsQuestions() {
        product(1, 3600);
        db.update("DELETE FROM questions");
        db.update("INSERT INTO questions (id, product_id, asker_id, question, created_at) VALUES (1, 1, ?, 'Works?', ?)",
            BUYER, TimeUtils.now());
        assertThrows(IllegalArgumentException.class, () -> sellers.answerQuestion(BUYER, 1, "No").block());
        assertEquals(0, count("SELECT COUNT(*) FROM questions WHERE answer IS NOT NULL"));
        sellers.answerQuestion(SELLER, 1, "Yes").block();
        assertEquals(1, count("SELECT COUNT(*) FROM questions WHERE answer = 'Yes'"));
        db.update("DELETE FROM questions");
    }
}
