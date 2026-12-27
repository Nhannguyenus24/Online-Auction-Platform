package products.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.auction.constants.ServiceConstants;
import com.auction.entities.database.Order;
import com.auction.entities.database.Product;

import products.repository.NotificationRepository;
import products.repository.OrderRepository;
import products.repository.ProductRepository;
import products.repository.ProxyBidRepository;
import products.repository.ReviewRepository;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

@ExtendWith(MockitoExtension.class)
class BidderServiceTest {
    private static final int SELLER = 2, BIDDER = 3, RIVAL = 4;

    @Mock ProductRepository products;
    @Mock ProxyBidRepository proxies;
    @Mock OrderRepository orders;
    @Mock NotificationRepository notifications;
    @Mock ReviewRepository reviews;
    @InjectMocks BidderService service;

    @Test
    void maximumsAndIdsAreHiddenFromOtherViewers() {
        Product product = new Product();
        product.setSellerId(SELLER);
        assertEquals(777_000, BidderService.visibleAmount(777_000, 100_000, BIDDER, BIDDER));
        assertEquals(100_000, BidderService.visibleAmount(777_000, 100_000, BIDDER, RIVAL));
        assertEquals(100_000, BidderService.visibleAmount(777_000, 100_000, BIDDER, SELLER));
        assertEquals(0, BidderService.visibleBidderId(product, BIDDER, RIVAL));
        assertEquals(BIDDER, BidderService.visibleBidderId(product, BIDDER, SELLER));
    }

    @Test
    void paidOrderCannotGoBackToPending() {
        Order order = new Order();
        order.setId(9);
        order.setBuyerId(BIDDER);
        order.setPaymentStatus("completed");
        when(orders.findByIdForUpdate(9)).thenReturn(Mono.just(order));

        StepVerifier.create(service.updateOrderPaymentIntent(9, BIDDER, "pi_new", "pending", null))
            .expectErrorMessage(ServiceConstants.ERROR_ORDER_ALREADY_PAID).verify();
    }
}
