package products.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.reactive.TransactionalOperator;

import com.auction.constants.ServiceConstants;
import com.auction.entities.database.Order;
import com.auction.entities.database.Product;
import com.auction.entities.database.User;
import com.auction.entities.msg.RabbitMessage;
import com.auction.rabbitmq.services.ReactiveRabbitProducer;
import com.auction.redis.service.ReactiveRedisService;
import com.auction.utils.TimeUtils;

import products.repository.NotificationRepository;
import products.repository.OrderRepository;
import products.repository.ProductRepository;
import products.repository.ReviewRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

@ExtendWith(MockitoExtension.class)
class BidderServiceTest {
    private static final int PRODUCT = 1, SELLER = 2, BIDDER = 3, RIVAL = 4;

    @Mock ProductRepository products;
    @Mock ReactiveRedisService redis;
    @Mock AuctionCloser closer;
    @Mock TransactionalOperator tx;
    @Mock OrderRepository orders;
    @Mock ReactiveRabbitProducer rabbit;
    @Mock NotificationRepository notifications;
    @Mock ReviewRepository reviews;

    BidderService service;

    @BeforeEach
    void setUp() {
        service = new BidderService(products, redis, closer, tx, orders, rabbit, notifications, reviews);
        lenient().when(products.findByIdForUpdate(PRODUCT)).thenReturn(Mono.just(product()));
        lenient().when(products.getBannedUserIds(PRODUCT)).thenReturn(Flux.empty());
        lenient().when(products.findUserById(anyInt())).thenAnswer(i -> Mono.just(user(i.getArgument(0), 5, 0)));
        lenient().when(tx.transactional(any(Mono.class))).thenAnswer(i -> i.getArgument(0));
    }

    private static Product product() {
        Product product = new Product();
        product.setId(PRODUCT);
        product.setSellerId(SELLER);
        product.setTitle("Lamp");
        product.setStatus("active");
        product.setCurrentPrice(new BigDecimal("100000"));
        product.setStepPrice(new BigDecimal("10000"));
        product.setBuyNowPrice(new BigDecimal("900000"));
        product.setStartsAt(TimeUtils.now().minusDays(1));
        product.setEndsAt(TimeUtils.now().plusDays(1));
        product.setIsAutoExtend(false);
        product.setBidsCount(1);
        return product;
    }

    private static User user(int id, int positive, int negative) {
        User user = new User();
        user.setId(id);
        user.setEmail("user" + id + "@example.com");
        user.setFullName("User " + id);
        user.setPositiveReviews(positive);
        user.setNegativeReviews(negative);
        return user;
    }

    private void assertRejectedEverywhere(int userId, String message) {
        StepVerifier.create(service.placeBid(PRODUCT, userId, 200_000)).expectErrorMessage(message).verify();
        StepVerifier.create(service.buyNowProduct(PRODUCT, userId)).expectErrorMessage(message).verify();
        verify(products, never()).insertBid(any(), any(), any(), any());
        verify(orders, never()).createOrder(any(), any(), any(), any());
    }

    @Test
    void sellerCannotBidOnOrBuyTheirOwnProduct() {
        assertRejectedEverywhere(SELLER, ServiceConstants.ERROR_SELLER_CANNOT_BID);
    }

    @Test
    void bannedBidderCannotBidOrBuy() {
        when(products.getBannedUserIds(PRODUCT)).thenReturn(Flux.just(RIVAL, BIDDER));
        assertRejectedEverywhere(BIDDER, ServiceConstants.ERROR_BIDDER_BANNED);
    }

    @Test
    void badlyRatedBidderCannotBidOrBuy() {
        when(products.findUserById(BIDDER)).thenReturn(Mono.just(user(BIDDER, 1, 9)));
        assertRejectedEverywhere(BIDDER, ServiceConstants.ERROR_USER_RATING_TOO_LOW);
    }

    @Test
    void endedAuctionAcceptsNothingEvenIfItIsNotClosedYet() {
        Product due = product();
        due.setEndsAt(TimeUtils.now().minusSeconds(1));
        when(products.findByIdForUpdate(PRODUCT)).thenReturn(Mono.just(due));
        assertRejectedEverywhere(BIDDER, ServiceConstants.ERROR_AUCTION_HAS_ENDED);
    }

    @Test
    void nonFiniteAmountsAreRejected() {
        for (double amount : new double[] {Double.NaN, Double.POSITIVE_INFINITY}) {
            StepVerifier.create(service.placeBid(PRODUCT, BIDDER, amount))
                .expectErrorMessage(ServiceConstants.ERROR_INVALID_BID_AMOUNT).verify();
        }
    }

    private void acceptBids(Object leader, Object second, double leaderMax, double secondMax) {
        when(products.insertBid(any(), any(), any(), any())).thenReturn(Mono.empty());
        when(products.updateProductPrice(any(), any())).thenReturn(Mono.empty());
        when(products.updateProductEndTime(any(), any())).thenReturn(Mono.empty());
        lenient().when(redis.hSet(anyString(), anyString(), any())).thenReturn(Mono.just(true));
        lenient().when(redis.expire(anyString(), any())).thenReturn(Mono.just(true));
        when(redis.zAdd(anyString(), any(), anyDouble())).thenReturn(Mono.just(true));
        when(redis.zRevRange(anyString(), eq(0L), eq(1L))).thenReturn(Flux.just(leader, second));
        when(redis.zRevRange(anyString(), eq(0L), eq(0L))).thenReturn(Flux.just(leader));
        when(redis.zScore(anyString(), eq(leader))).thenReturn(Mono.just(leaderMax));
        when(redis.zScore(anyString(), eq(second))).thenReturn(Mono.just(secondMax));
    }

    @Test
    void outbidEmailShowsThePublicPriceNotTheRivalsMaximum() {
        acceptBids("3", "4", 777_000, 150_000);
        when(redis.hGetAll(anyString())).thenReturn(Mono.just(Map.of(
            "bidAmount", "150000", "email", "rival@example.com", "userName", "Rival")));
        when(rabbit.sendToQueue(anyString(), any())).thenReturn(Mono.empty());

        StepVerifier.create(service.placeBid(PRODUCT, BIDDER, 777_000))
            .assertNext(result -> {
                assertEquals(160_000, result.currentPrice());
                assertEquals(170_000, result.nextMinBid());
                assertTrue(result.isHighestBidder());
            }).verifyComplete();

        ArgumentCaptor<RabbitMessage> sent = ArgumentCaptor.forClass(RabbitMessage.class);
        verify(rabbit).sendToQueue(anyString(), sent.capture());
        String payload = sent.getValue().getPayload().toString();
        assertTrue(payload.contains("160000"), payload);
        assertFalse(payload.contains("777000"), payload);
    }

    @Test
    void bidderBeatenByAHigherMaximumIsToldSo() {
        acceptBids("4", "3", 500_000, 200_000);
        StepVerifier.create(service.placeBid(PRODUCT, BIDDER, 200_000))
            .assertNext(result -> {
                assertFalse(result.isHighestBidder());
                assertEquals(210_000, result.currentPrice());
            }).verifyComplete();
    }

    @Test
    void maximumsAndIdsAreHiddenFromOtherViewers() {
        Product product = product();
        assertEquals(777_000, BidderService.visibleAmount(777_000, product, BIDDER, BIDDER));
        assertEquals(100_000, BidderService.visibleAmount(777_000, product, BIDDER, RIVAL));
        assertEquals(100_000, BidderService.visibleAmount(777_000, product, BIDDER, SELLER));
        assertEquals(0, BidderService.visibleBidderId(product, BIDDER, RIVAL));
        assertEquals(BIDDER, BidderService.visibleBidderId(product, BIDDER, SELLER));
    }

    @Test
    void paidOrderCannotGoBackToPending() {
        Order order = new Order();
        order.setId(9);
        order.setBuyerId(BIDDER);
        order.setPaymentStatus("completed");
        when(orders.findById(9)).thenReturn(Mono.just(order));

        StepVerifier.create(service.updateOrderPaymentIntent(9, BIDDER, "pi_new", "pending", null))
            .expectErrorMessage(ServiceConstants.ERROR_ORDER_ALREADY_PAID).verify();
    }
}
