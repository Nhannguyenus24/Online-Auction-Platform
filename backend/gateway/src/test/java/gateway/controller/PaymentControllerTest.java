package gateway.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import com.auction.proto.user.ConfirmPaymentResponse;
import com.auction.proto.user.GetOrderByIdResponse;
import com.auction.proto.user.OrderDetail;
import com.auction.proto.user.UpdateOrderPaymentIntentResponse;
import com.stripe.model.PaymentIntent;
import com.stripe.net.Webhook;

import gateway.grpc.BidderGrpcClient;
import gateway.service.StripeService;
import reactor.core.publisher.Mono;

@ExtendWith(MockitoExtension.class)
class PaymentControllerTest {
    private static final int ORDER = 9, BUYER = 3;
    private static final double AMOUNT = 1_500_000;

    @Spy StripeService stripe = new StripeService();
    @Mock BidderGrpcClient grpc;

    PaymentController controller;

    @BeforeEach
    void setUp() {
        controller = new PaymentController(stripe, grpc);
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(String.valueOf(BUYER), null));
        lenient().when(grpc.confirmPayment(any())).thenReturn(Mono.just(ConfirmPaymentResponse.newBuilder()
            .setSuccess(true).setOrder(OrderDetail.newBuilder().setId(ORDER).setPaymentStatus("completed")).build()));
        lenient().when(grpc.updateOrderPaymentIntent(any())).thenReturn(Mono.just(
            UpdateOrderPaymentIntentResponse.newBuilder().setSuccess(true).build()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void order(int buyerId, String status, String intentId) {
        when(grpc.getOrderById(any())).thenReturn(Mono.just(GetOrderByIdResponse.newBuilder().setSuccess(true)
            .setOrder(OrderDetail.newBuilder().setId(ORDER).setBuyerId(buyerId).setAmount(AMOUNT)
                .setPaymentStatus(status).setStripePaymentIntentId(intentId)).build()));
    }

    private static PaymentIntent intent(String status, long amount, String currency, int orderId, int userId) {
        PaymentIntent intent = new PaymentIntent();
        intent.setId("pi_1");
        intent.setClientSecret("secret");
        intent.setStatus(status);
        intent.setAmount(amount);
        intent.setCurrency(currency);
        intent.setMetadata(Map.of("orderId", String.valueOf(orderId), "userId", String.valueOf(userId)));
        return intent;
    }

    private int confirmWith(PaymentIntent intent) throws Exception {
        order(BUYER, "pending", "pi_1");
        doReturn(intent).when(stripe).retrievePaymentIntent("pi_1");
        return controller.confirmPayment(Map.of("orderId", ORDER, "paymentIntentId", "pi_1")).getStatusCode().value();
    }

    @Test
    void amountAndCurrencyFromTheClientAreIgnored() throws Exception {
        order(BUYER, "pending", "");
        doReturn(intent("requires_payment_method", 1_500_000, "vnd", ORDER, BUYER))
            .when(stripe).createPaymentIntent(anyDouble(), anyInt(), anyInt(), any());

        var response = controller.createPaymentIntent(Map.of("orderId", ORDER, "amount", 1, "currency", "usd"));

        assertEquals(200, response.getStatusCode().value());
        assertEquals("vnd", response.getBody().getData().get("currency"));
        verify(stripe).createPaymentIntent(eq(AMOUNT), eq(ORDER), eq(BUYER), any());
    }

    @Test
    void paymentWithoutAnOrderIsRefused() {
        assertEquals(400, controller.createPaymentIntent(Map.of("amount", 1)).getStatusCode().value());
    }

    @Test
    void onlyTheBuyerCanPayAndOnlyOnce() throws Exception {
        order(BUYER + 1, "pending", "");
        assertEquals(403, controller.createPaymentIntent(Map.of("orderId", ORDER)).getStatusCode().value());
        order(BUYER, "completed", "pi_1");
        assertEquals(409, controller.createPaymentIntent(Map.of("orderId", ORDER)).getStatusCode().value());
        verify(stripe, never()).createPaymentIntent(anyDouble(), anyInt(), anyInt(), any());
    }

    @Test
    void aCancelledOrderCannotBePaid() throws Exception {
        when(grpc.getOrderById(any())).thenReturn(Mono.just(GetOrderByIdResponse.newBuilder().setSuccess(true)
            .setOrder(OrderDetail.newBuilder().setId(ORDER).setBuyerId(BUYER).setAmount(AMOUNT)
                .setStatus("cancelled").setPaymentStatus("pending")).build()));
        assertEquals(409, controller.createPaymentIntent(Map.of("orderId", ORDER)).getStatusCode().value());
        verify(stripe, never()).createPaymentIntent(anyDouble(), anyInt(), anyInt(), any());
    }

    @Test
    void twoTabsStartTheSamePaymentButANewAttemptStartsAnother() throws Exception {
        doReturn(intent("requires_payment_method", 1_500_000, "vnd", ORDER, BUYER))
            .when(stripe).createPaymentIntent(anyDouble(), anyInt(), anyInt(), any());
        order(BUYER, "pending", "");
        controller.createPaymentIntent(Map.of("orderId", ORDER));
        controller.createPaymentIntent(Map.of("orderId", ORDER));
        doReturn(intent("canceled", 1_500_000, "vnd", ORDER, BUYER)).when(stripe).retrievePaymentIntent("pi_0");
        order(BUYER, "pending", "pi_0");
        controller.createPaymentIntent(Map.of("orderId", ORDER));

        var keys = ArgumentCaptor.forClass(String.class);
        verify(stripe, times(3)).createPaymentIntent(anyDouble(), anyInt(), anyInt(), keys.capture());
        assertEquals(keys.getAllValues().get(0), keys.getAllValues().get(1));
        assertNotEquals(keys.getAllValues().get(0), keys.getAllValues().get(2));
    }

    @Test
    void reopeningThePageReusesTheOpenPayment() throws Exception {
        order(BUYER, "pending", "pi_1");
        doReturn(intent("requires_payment_method", 1_500_000, "vnd", ORDER, BUYER)).when(stripe).retrievePaymentIntent("pi_1");
        assertEquals(200, controller.createPaymentIntent(Map.of("orderId", ORDER)).getStatusCode().value());
        verify(stripe, never()).createPaymentIntent(anyDouble(), anyInt(), anyInt(), any());
    }

    @Test
    void paidButUnconfirmedOrderIsConfirmedInsteadOfChargedAgain() throws Exception {
        order(BUYER, "pending", "pi_1");
        doReturn(intent("succeeded", 1_500_000, "vnd", ORDER, BUYER)).when(stripe).retrievePaymentIntent("pi_1");
        assertEquals(409, controller.createPaymentIntent(Map.of("orderId", ORDER)).getStatusCode().value());
        verify(grpc).confirmPayment(any());
        verify(stripe, never()).createPaymentIntent(anyDouble(), anyInt(), anyInt(), any());
    }

    @Test
    void completedPaymentIsConfirmed() throws Exception {
        assertEquals(200, confirmWith(intent("succeeded", 1_500_000, "vnd", ORDER, BUYER)));
        verify(grpc).confirmPayment(any());
    }

    @Test
    void unpaidOrForeignPaymentsAreNotConfirmed() throws Exception {
        assertEquals(400, confirmWith(intent("requires_payment_method", 1_500_000, "vnd", ORDER, BUYER)));
        assertEquals(400, confirmWith(intent("succeeded", 1, "vnd", ORDER, BUYER)));
        assertEquals(400, confirmWith(intent("succeeded", 1_500_000, "usd", ORDER, BUYER)));
        assertEquals(400, confirmWith(intent("succeeded", 1_500_000, "vnd", ORDER + 1, BUYER)));
        assertEquals(400, confirmWith(intent("succeeded", 1_500_000, "vnd", ORDER, BUYER + 1)));
        verify(grpc, never()).confirmPayment(any());
    }

    private int webhook(String type, String secret, long timestamp) throws Exception {
        ReflectionTestUtils.setField(stripe, "webhookSecret", "whsec_test");
        String payload = "{\"type\":\"" + type + "\",\"data\":{\"object\":{\"id\":\"pi_1\"}}}";
        String signature = "t=" + timestamp + ",v1="
            + Webhook.Util.computeHmacSha256(secret, timestamp + "." + payload);
        return controller.stripeWebhook(payload, signature).getStatusCode().value();
    }

    private static long now() {
        return System.currentTimeMillis() / 1000;
    }

    @Test
    void signedWebhookMarksTheOrderPaid() throws Exception {
        order(BUYER, "pending", "pi_1");
        doReturn(intent("succeeded", 1_500_000, "vnd", ORDER, BUYER)).when(stripe).retrievePaymentIntent("pi_1");
        assertEquals(200, webhook("payment_intent.succeeded", "whsec_test", now()));
        verify(grpc).confirmPayment(any());
    }

    @Test
    void repeatedOrMismatchedWebhookChangesNothing() throws Exception {
        order(BUYER, "completed", "pi_1");
        doReturn(intent("succeeded", 1_500_000, "vnd", ORDER, BUYER)).when(stripe).retrievePaymentIntent("pi_1");
        assertEquals(200, webhook("payment_intent.succeeded", "whsec_test", now()));

        order(BUYER, "pending", "pi_1");
        doReturn(intent("succeeded", 1, "vnd", ORDER, BUYER)).when(stripe).retrievePaymentIntent("pi_1");
        assertEquals(200, webhook("payment_intent.succeeded", "whsec_test", now()));
        verify(grpc, never()).confirmPayment(any());
    }

    @Test
    void forgedOldAndUnrelatedWebhooksAreNotProcessed() throws Exception {
        assertEquals(400, webhook("payment_intent.succeeded", "whsec_guess", now()));
        assertEquals(400, webhook("payment_intent.succeeded", "whsec_test", now() - 3600));
        assertEquals(200, webhook("charge.refunded", "whsec_test", now()));
        verify(grpc, never()).getOrderById(any());
    }

    @Test
    void stripeIsAskedToRetryWhenTheOrderCannotBeUpdated() throws Exception {
        order(BUYER, "pending", "pi_1");
        doReturn(intent("succeeded", 1_500_000, "vnd", ORDER, BUYER)).when(stripe).retrievePaymentIntent("pi_1");
        when(grpc.confirmPayment(any())).thenReturn(Mono.error(new IllegalStateException("products is down")));
        assertEquals(500, webhook("payment_intent.succeeded", "whsec_test", now()));
    }
}
