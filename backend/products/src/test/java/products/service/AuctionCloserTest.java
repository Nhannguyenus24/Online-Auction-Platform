package products.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.reactive.TransactionalOperator;

import com.auction.entities.database.Product;
import com.auction.rabbitmq.services.ReactiveRabbitProducer;
import com.auction.utils.TimeUtils;

import products.repository.OrderRepository;
import products.repository.ProductRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

@ExtendWith(MockitoExtension.class)
class AuctionCloserTest {
    private static final int PRODUCT = 1, SELLER = 2, WINNER = 3;

    @Mock ProductRepository products;
    @Mock OrderRepository orders;
    @Mock ReactiveRabbitProducer rabbit;
    @Mock TransactionalOperator tx;

    AuctionCloser closer;

    @BeforeEach
    void setUp() {
        closer = new AuctionCloser(products, orders, rabbit, tx);
        lenient().when(tx.transactional(any(Mono.class))).thenAnswer(i -> i.getArgument(0));
        lenient().when(products.findById(anyInt())).thenAnswer(i -> Mono.just(product(i.getArgument(0))));
        lenient().when(products.getUserFullName(any())).thenReturn(Mono.just("Name"));
        lenient().when(products.getProductImages(any())).thenReturn(Flux.empty());
        lenient().when(orders.createOrder(any(), any(), any(), any())).thenReturn(Mono.empty());
        lenient().when(orders.findOrderIdByProductAndUsers(any(), any(), any())).thenReturn(Mono.just(9));
        lenient().when(orders.createConversation(any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(Mono.empty());
        lenient().when(rabbit.sendToQueue(any(), any())).thenReturn(Mono.empty());
    }

    private static Product product(int id) {
        Product product = new Product();
        product.setId(id);
        product.setSellerId(SELLER);
        product.setTitle("Lamp");
        product.setCurrentPrice(new BigDecimal("160000"));
        product.setEndsAt(TimeUtils.now().minusMinutes(5));
        product.setBidsCount(2);
        return product;
    }

    @Test
    void auctionOverdueSinceBeforeARestartIsSettled() {
        when(products.findDueAuctionIds(any(), anyInt())).thenReturn(Flux.just(PRODUCT));
        when(products.claimDueAuction(eq(PRODUCT), any())).thenReturn(Mono.just(1));
        when(products.findWinnerId(PRODUCT)).thenReturn(Mono.just(WINNER));

        closer.closeDueAuctions();

        verify(orders).createOrder(PRODUCT, WINNER, SELLER, 160_000d);
        verify(rabbit, times(2)).sendToQueue(any(), any());
    }

    @Test
    void auctionExtendedOrClosedByAnotherInstanceIsLeftAlone() {
        when(products.claimDueAuction(eq(PRODUCT), any())).thenReturn(Mono.just(0));

        StepVerifier.create(closer.close(PRODUCT)).verifyComplete();

        verify(orders, never()).createOrder(any(), any(), any(), any());
        verify(rabbit, never()).sendToQueue(any(), any());
    }

    @Test
    void auctionWithoutBidsCreatesNoOrder() {
        when(products.claimDueAuction(eq(PRODUCT), any())).thenReturn(Mono.just(1));
        when(products.findWinnerId(PRODUCT)).thenReturn(Mono.empty());

        StepVerifier.create(closer.close(PRODUCT)).verifyComplete();

        verify(orders, never()).createOrder(any(), any(), any(), any());
        verify(rabbit, times(1)).sendToQueue(any(), any());
    }

    @Test
    void oneFailingAuctionDoesNotBlockTheNext() {
        when(products.findDueAuctionIds(any(), anyInt())).thenReturn(Flux.just(7, PRODUCT));
        when(products.claimDueAuction(eq(7), any())).thenReturn(Mono.error(new IllegalStateException("db")));
        when(products.claimDueAuction(eq(PRODUCT), any())).thenReturn(Mono.just(1));
        when(products.findWinnerId(PRODUCT)).thenReturn(Mono.just(WINNER));

        closer.closeDueAuctions();

        verify(orders).createOrder(PRODUCT, WINNER, SELLER, 160_000d);
    }
}
