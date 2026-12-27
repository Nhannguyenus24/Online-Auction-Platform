package gateway.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.auctionplatform.seller.grpc.UpdateOrderStatusResponse;
import com.auction.proto.user.GetOrderByIdResponse;
import com.auction.proto.user.OrderDetail;

import gateway.grpc.BidderGrpcClient;
import gateway.grpc.RatingGrpcClient;
import gateway.grpc.SellerGrpcClient;
import gateway.service.CloudinaryService;
import gateway.service.StripeService;
import reactor.core.publisher.Mono;

class SellerControllerTest {
    private final SellerGrpcClient seller = mock(SellerGrpcClient.class);
    private final BidderGrpcClient bidder = mock(BidderGrpcClient.class);
    private final StripeService stripe = mock(StripeService.class);
    private final SellerController controller = new SellerController(seller, mock(RatingGrpcClient.class),
        mock(CloudinaryService.class), bidder, stripe);

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("1", null));
        when(bidder.getOrderById(any())).thenReturn(Mono.just(GetOrderByIdResponse.newBuilder().setSuccess(true)
            .setOrder(OrderDetail.newBuilder().setId(9).setStripePaymentIntentId("pi_1")).build()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private int change(String status, boolean accepted) {
        when(seller.updateOrderStatus(any())).thenReturn(Mono.just(
            UpdateOrderStatusResponse.newBuilder().setSuccess(accepted).build()));
        return controller.updateOrderStatus(9, Map.of("status", status)).getStatusCode().value();
    }

    @Test
    void cancellingAnOrderStopsItsOpenPayment() throws Exception {
        assertEquals(200, change("cancelled", true));
        verify(stripe).cancelPaymentIntent("pi_1");
    }

    @Test
    void nothingElseStopsAPayment() throws Exception {
        assertEquals(400, change("cancelled", false));
        assertEquals(200, change("processing", true));
        verify(stripe, never()).cancelPaymentIntent(any());
    }

    @Test
    void theOrderStaysCancelledWhenStripeFails() throws Exception {
        doThrow(new IllegalStateException("Stripe is down")).when(stripe).cancelPaymentIntent("pi_1");
        assertEquals(200, change("cancelled", true));
    }
}
