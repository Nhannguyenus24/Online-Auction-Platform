package products.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.reactive.TransactionalOperator;

import com.auction.constants.ServiceConstants;
import com.auction.utils.TimeUtils;

import io.micrometer.core.instrument.MeterRegistry;
import products.AuctionIntegrationTest;
import products.repository.ProductRepository;
import products.repository.ProxyBidRepository;
import products.service.AuctionService.BidRequest;
import products.service.AuctionService.PlaceBidResult;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

class AuctionConcurrencyTest extends AuctionIntegrationTest {
    private static final int ANN = FIRST_BIDDER, BOB = FIRST_BIDDER + 1, CAT = FIRST_BIDDER + 2;

    @Autowired AuctionService auctions;
    @Autowired AuctionCloser closer;
    @Autowired OutboxRelay relay;
    @Autowired AuctionMetrics metrics;
    @Autowired MeterRegistry registry;
    @Autowired ProductRepository products;
    @Autowired ProxyBidRepository proxies;
    @Autowired OrderPlacer orderPlacer;
    @Autowired AuctionEvents events;
    @Autowired TransactionalOperator tx;

    private Mono<PlaceBidResult> bid(int product, int bidder, long amount, String key) {
        return auctions.placeBid(new BidRequest(product, bidder, BigDecimal.valueOf(amount), key, true));
    }

    private PlaceBidResult bidNow(int product, int bidder, long amount) {
        return bid(product, bidder, amount, "").block();
    }

    private void assertRefused(Mono<?> action, String message) {
        StepVerifier.create(action).expectErrorMessage(message).verify();
    }

    private long price(int product) {
        return db.queryForObject("SELECT current_price FROM products WHERE id = ?", BigDecimal.class, product).longValueExact();
    }

    private Integer leader(int product) {
        return db.queryForObject("SELECT highest_bidder_id FROM products WHERE id = ?", Integer.class, product);
    }

    private void endAuction(int product) {
        db.update("UPDATE products SET ends_at = ends_at - INTERVAL 7 DAY WHERE id = ?", product);
    }

    /** Subscribe to everything at once on separate threads; errors become empty. */
    private static <T> List<T> allAtOnce(List<Mono<T>> actions) {
        return Flux.fromIterable(actions)
            .flatMap(action -> action.subscribeOn(Schedulers.boundedElastic()).onErrorResume(e -> Mono.empty()),
                actions.size())
            .collectList().block();
    }

    @Test
    void hundredSimultaneousBidsLeaveAConsistentAuction() {
        int product = product(1, 3600);
        Random random = new Random(42);
        List<PlaceBidResult> accepted = allAtOnce(IntStream.range(0, 100)
            .mapToObj(i -> bid(product, FIRST_BIDDER + i % BIDDERS, 100_000 + 10_000L * random.nextInt(200), ""))
            .toList());

        assertTrue(accepted.size() > 1, "accepted " + accepted.size());
        assertEquals(accepted.size(), count("SELECT COUNT(*) FROM bids"));
        assertEquals(accepted.size(), count("SELECT bids_count FROM products WHERE id = 1"));

        // The leader is the highest maximum, the earliest one on a tie
        Map<String, Object> best = db.queryForMap(
            "SELECT bidder_id, max_amount FROM proxy_bids ORDER BY max_amount DESC, placed_bid_id LIMIT 1");
        assertEquals(best.get("bidder_id"), leader(product));
        assertTrue(price(product) <= ((BigDecimal) best.get("max_amount")).longValueExact());
        // The public price never went down
        assertEquals(0, count("""
            SELECT COUNT(*) FROM (SELECT price_after < LAG(price_after) OVER (ORDER BY id) AS fell FROM bids) b
            WHERE fell
            """));
        assertEquals(price(product), count("SELECT price_after FROM bids ORDER BY id DESC LIMIT 1"));
    }

    @Test
    void aBidRacingTheCloseIsEitherCountedOrRefused() throws InterruptedException {
        for (int round = 1; round <= 10; round++) {
            int product = product(round, 3600);
            bidNow(product, ANN, 200_000);
            // Many attempts of both kinds in the milliseconds around the end, which has second precision
            LocalDateTime end = TimeUtils.now().plusSeconds(1).truncatedTo(ChronoUnit.SECONDS);
            db.update("UPDATE products SET ends_at = ? WHERE id = ?", end, product);
            Thread.sleep(Math.max(0, Duration.between(TimeUtils.now(), end).toMillis() - 5));

            boolean bobIn = !allAtOnce(IntStream.range(0, 20)
                .mapToObj(i -> i % 2 == 0
                    ? bid(product, BOB, 500_000 + i, "").map(Object.class::cast)
                    : closer.close(product).then(Mono.<Object>empty()))
                .toList()).isEmpty();
            Thread.sleep(Math.max(0, Duration.between(TimeUtils.now(), end).toMillis() + 1));
            closer.close(product).block();

            assertEquals(1, count("SELECT COUNT(*) FROM orders WHERE product_id = ?", product));
            assertEquals(bobIn ? BOB : ANN,
                count("SELECT buyer_id FROM orders WHERE product_id = ?", product));
        }
    }

    @Test
    void lateBidsAreRefusedEvenBeforeTheAuctionIsClosed() {
        int product = product(1, -1);
        assertRefused(bid(product, ANN, 200_000, ""), ServiceConstants.ERROR_AUCTION_HAS_ENDED);
    }

    @Test
    void twoClosersCreateOneOrderPerAuction() {
        for (int id = 1; id <= 30; id++) {
            product(id, 3600);
            bidNow(id, ANN, 200_000);
            endAuction(id);
        }
        allAtOnce(IntStream.range(0, 120).mapToObj(i -> closer.close(i % 30 + 1).thenReturn(1)).toList());

        assertEquals(30, count("SELECT COUNT(*) FROM orders"));
        assertEquals(30, count("SELECT COUNT(DISTINCT product_id) FROM orders"));
        assertEquals(30, count("SELECT COUNT(*) FROM outbox_events WHERE routing_key = 'order.created'"));
        assertEquals(60, count("SELECT COUNT(*) FROM outbox_events WHERE payload LIKE '%ENDED_AUCTION%'"));
    }

    @Test
    void crashWhileClosingLeavesNothingBehindAndIsRetried() {
        int product = product(1, 3600);
        bidNow(product, ANN, 200_000);
        endAuction(product);
        AuctionMails crash = mock(AuctionMails.class);
        when(crash.sold(any(), anyInt())).thenReturn(Mono.error(new IllegalStateException("killed")));

        assertRefused(new AuctionCloser(products, proxies, orderPlacer, crash, events, tx).close(product), "killed");
        assertEquals(0, count("SELECT COUNT(*) FROM orders"));
        assertEquals(1, count("SELECT COUNT(*) FROM products WHERE status = 'active'"));

        closer.closeDueAuctions(); // the service is back
        assertEquals(1, count("SELECT COUNT(*) FROM orders WHERE buyer_id = ? AND amount = 100000", ANN));
    }

    @Test
    void watchersHearThePriceButNoSecrets() {
        int product = product(1, 3600);
        bidNow(product, ANN, 777_000);
        bidNow(product, BOB, 200_000);
        auctions.banBidder(product, SELLER, ANN, "spam").block();
        endAuction(product);
        closer.close(product).block();

        List<String> events = db.queryForList(
            "SELECT payload FROM outbox_events WHERE routing_key = 'price.changed' ORDER BY id", String.class);
        assertEquals(4, events.size());
        assertTrue(events.get(1).contains("\"currentPrice\":210000"), events.get(1));
        assertTrue(events.get(1).contains("\"bidsCount\":2"), events.get(1));
        assertTrue(events.get(3).contains("\"status\":\"ended\""), events.get(3));
        assertTrue(events.stream().noneMatch(e -> e.contains("777000") || e.contains("idder\"") || e.contains("user")));
    }

    @Test
    void sendingTheSameBidAgainPlacesItOnce() {
        int product = product(1, 3600);
        String key = UUID.randomUUID().toString();
        List<PlaceBidResult> results = allAtOnce(IntStream.range(0, 10)
            .mapToObj(i -> bid(product, ANN, 300_000, key)).toList());

        assertEquals(10, results.size());
        assertEquals(1, results.stream().map(PlaceBidResult::bidId).distinct().count());
        assertEquals(1, count("SELECT COUNT(*) FROM bids"));
        assertRefused(bid(product, ANN, 400_000, key), ServiceConstants.ERROR_BID_KEY_REUSED);

        // Also after the end: the bidder learns that the first attempt went through
        endAuction(product);
        assertEquals(results.get(0).bidId(), bid(product, ANN, 300_000, key).block().bidId());
    }

    @Test
    void proxyBiddingFollowsTheRules() {
        int product = product(1, 3600);
        assertRefused(bid(product, ANN, 99_999, ""), "Max bid amount must be at least 100000.00");

        PlaceBidResult first = bidNow(product, ANN, 500_000);
        assertEquals(100_000, first.currentPrice().intValueExact());
        assertTrue(first.isHighestBidder());

        PlaceBidResult beaten = bidNow(product, BOB, 300_000);
        assertFalse(beaten.isHighestBidder());
        assertEquals(310_000, beaten.currentPrice().intValueExact());
        assertEquals(320_000, beaten.nextMinBid().intValueExact());

        // Raising your own maximum is free, lowering it is refused
        assertEquals(310_000, bidNow(product, ANN, 600_000).currentPrice().intValueExact());
        assertRefused(bid(product, ANN, 550_000, ""),
            String.format(ServiceConstants.ERROR_BID_NOT_RAISED, "600000.00"));

        // The tie goes to the earlier bid
        assertFalse(bidNow(product, BOB, 600_000).isHighestBidder());
        assertEquals(600_000, price(product));
    }

    @Test
    void outbidMailGoesToTheOldLeaderWithoutTheNewMaximum() {
        int product = product(1, 3600);
        bidNow(product, ANN, 200_000);
        bidNow(product, ANN, 250_000);
        assertEquals(0, count("SELECT COUNT(*) FROM outbox_events WHERE routing_key LIKE 'mail.%'"));

        bidNow(product, BOB, 777_000);
        String mail = db.queryForObject("SELECT payload FROM outbox_events WHERE routing_key LIKE 'mail.%'", String.class);
        assertTrue(mail.contains("\"userId\":\"" + ANN + "\"") && mail.contains("260000.00"), mail);
        assertFalse(mail.contains("777000"), mail);
    }

    @Test
    void banningTheLeaderHandsTheAuctionToTheNext() {
        int product = product(1, 3600);
        bidNow(product, ANN, 200_000);
        bidNow(product, BOB, 300_000);
        bidNow(product, CAT, 900_000);
        assertEquals(310_000, price(product));

        auctions.banBidder(product, SELLER, CAT, "spam").block();
        assertEquals(BOB, leader(product));
        assertEquals(210_000, price(product));
        assertRefused(bid(product, CAT, 900_000, ""), ServiceConstants.ERROR_BIDDER_BANNED);
        assertRefused(auctions.banBidder(product, SELLER, CAT, "again"), ServiceConstants.ERROR_BIDDER_ALREADY_BANNED);
        assertRefused(auctions.banBidder(product, ANN, BOB, "not mine"), ServiceConstants.ERROR_PRODUCT_OWNER_MISMATCH);

        auctions.banBidder(product, SELLER, BOB, "spam").block();
        assertEquals(100_000, price(product));
        auctions.banBidder(product, SELLER, ANN, "spam").block();
        assertNull(leader(product));

        endAuction(product);
        closer.closeDueAuctions();
        assertEquals(0, count("SELECT COUNT(*) FROM orders"));
    }

    @Test
    void sellerAndBadlyRatedUsersCannotTakePart() {
        int product = product(1, 3600);
        db.update("UPDATE users SET positive_reviews = 1, negative_reviews = 9 WHERE id = ?", BOB);
        for (var refusal : Map.of(SELLER, ServiceConstants.ERROR_SELLER_CANNOT_BID,
                BOB, ServiceConstants.ERROR_USER_RATING_TOO_LOW).entrySet()) {
            assertRefused(bid(product, refusal.getKey(), 200_000, ""), refusal.getValue());
            assertRefused(auctions.buyNow(product, refusal.getKey()), refusal.getValue());
        }
        assertEquals(0, count("SELECT COUNT(*) FROM bids") + count("SELECT COUNT(*) FROM orders"));
    }

    @Test
    void impossibleAmountsAreRefusedAndUnusualOnesNeedConfirmation() {
        int product = product(1, 3600);
        for (String amount : new String[] {"0", "-5", "200000.001"}) {
            assertRefused(auctions.placeBid(new BidRequest(product, ANN, new BigDecimal(amount), "", true)),
                ServiceConstants.ERROR_INVALID_BID_AMOUNT);
        }
        assertRefused(bid(product, ANN, 1_000_000_001, ""),
            String.format(ServiceConstants.ERROR_BID_TOO_HIGH, "1000000000"));

        BidRequest typo = new BidRequest(product, ANN, new BigDecimal("2000000"), "", false);
        StepVerifier.create(auctions.placeBid(typo))
            .expectError(AuctionService.ConfirmationRequiredException.class).verify();
        assertEquals(0, count("SELECT COUNT(*) FROM bids"));
        assertTrue(bidNow(product, ANN, 2_000_000).isHighestBidder());
    }

    @Test
    void lateBidExtendsTheAuction() {
        int product = product(1, 60);
        db.update("UPDATE products SET is_auto_extend = true WHERE id = 1");
        bidNow(product, ANN, 200_000);
        assertEquals(1, count("SELECT COUNT(*) FROM products WHERE ends_at > ?",
            TimeUtils.now().plusSeconds(500)));
    }

    @Test
    void simultaneousBuyNowsSellOnce() {
        int product = product(1, 3600);
        allAtOnce(IntStream.range(0, 10).mapToObj(i -> auctions.buyNow(product, FIRST_BIDDER + i)).toList());
        assertEquals(1, count("SELECT COUNT(*) FROM orders WHERE amount = 900000"));
        assertEquals(leader(product).longValue(), count("SELECT buyer_id FROM orders"));
    }

    @Test
    void databaseRefusesASecondLiveOrder() {
        product(1, 3600);
        String insert = "INSERT INTO orders (product_id, buyer_id, seller_id, amount, status) VALUES (1, ?, 1, 5, ?)";
        db.update(insert, ANN, "cancelled");
        db.update(insert, ANN, "pending");
        assertThrows(DuplicateKeyException.class, () -> db.update(insert, BOB, "pending"));
    }

    @Test
    void metricsShowOverdueAuctionsStuckEventsAndBids() {
        product(1, -3600);
        int open = product(2, 3600);
        bidNow(open, ANN, 200_000);
        metrics.timeBid(bid(open, BOB, 300_000, "")).block();
        assertRefused(metrics.timeBid(bid(1, BOB, 300_000, "")), ServiceConstants.ERROR_AUCTION_HAS_ENDED);
        db.update("UPDATE outbox_events SET created_at = created_at - INTERVAL 10 MINUTE");
        metrics.refresh();

        assertEquals(1, registry.get("auction.overdue").gauge().value());
        assertTrue(registry.get("outbox.oldest.age").gauge().value() >= 600);
        assertEquals(1, registry.get("auction.bid").tag("outcome", "accepted").timer().count());
        assertEquals(1, registry.get("auction.bid").tag("outcome", "refused").timer().count());
    }

    @Test
    void outboxKeepsEventsUntilTheBrokerHasThem() {
        int product = product(1, 3600);
        bidNow(product, ANN, 200_000);
        bidNow(product, BOB, 300_000);
        bidNow(product, CAT, 400_000);
        long events = count("SELECT COUNT(*) FROM outbox_events");

        when(rabbit.publishJson(anyString(), anyString(), anyString()))
            .thenReturn(Mono.error(new IllegalStateException("broker down")));
        relay.relay();
        assertEquals(events, count("SELECT COUNT(*) FROM outbox_events WHERE published_at IS NULL"));

        when(rabbit.publishJson(anyString(), anyString(), anyString())).thenReturn(Mono.empty());
        for (int round = 0; round < 20; round++) {
            List<Integer> sent = allAtOnce(List.of(relay.relayBatch(), relay.relayBatch(), relay.relayBatch()));
            assertEquals(3, sent.size(), "a relay failed");
            assertEquals(events, sent.stream().mapToInt(Integer::intValue).sum());
            db.update("UPDATE outbox_events SET published_at = NULL");
        }
        relay.relay();
        assertEquals(0, count("SELECT COUNT(*) FROM outbox_events WHERE published_at IS NULL"));
    }
}
