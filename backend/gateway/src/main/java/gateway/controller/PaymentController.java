package gateway.controller;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.auction.proto.user.ConfirmPaymentRequest;
import com.auction.proto.user.ConfirmPaymentResponse;
import com.auction.proto.user.GetOrderByIdRequest;
import com.auction.proto.user.GetOrderByIdResponse;
import com.auction.proto.user.OrderDetail;
import com.auction.proto.user.UpdateOrderPaymentIntentRequest;
import com.auction.proto.user.UpdateOrderPaymentIntentResponse;
import com.auction.constants.ServiceConstants;
import com.auction.dto.ApiResponse;
import com.stripe.exception.InvalidRequestException;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;

import gateway.exception.ClientMessage;
import gateway.grpc.BidderGrpcClient;
import gateway.service.StripeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api")
@Tag(name = "Payment", description = "Payment endpoints - requires authentication")
@SecurityRequirement(name = "bearerAuth")
public class PaymentController {
    private static final Logger log = LoggerFactory.getLogger(PaymentController.class);
    private static final String ORDER_ID_REQUIRED = "orderId is required";
    private static final String PAYMENT_INTENT_ID_REQUIRED = "paymentIntentId is required";
    private static final String ORDER_NOT_PAYABLE = "Only the buyer can pay for this order";
    private static final String ORDER_CANCELLED = "This order was cancelled";
    private static final String ALREADY_PAID = "This order has already been paid";
    private static final String PAYMENT_IN_PROGRESS = "A payment for this order is being processed. Try again shortly.";
    private static final String PAYMENT_MISMATCH = "The payment does not match this order. Please contact support.";
    private static final Duration GRPC_TIMEOUT = Duration.ofSeconds(10);

    private final StripeService stripeService;
    private final BidderGrpcClient bidderGrpcClient;

    public PaymentController(StripeService stripeService, BidderGrpcClient bidderGrpcClient) {
        this.stripeService = stripeService;
        this.bidderGrpcClient = bidderGrpcClient;
    }

    private int getUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return Integer.parseInt(authentication.getName());
    }
    
    @PostMapping("/create-payment-intent")
    @Operation(summary = "Create payment intent", description = "Create a Stripe payment intent for an order. The amount and currency come from the order. Requires authentication.")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createPaymentIntent(
            @RequestBody Map<String, Object> requestBody) {

        int userId = getUserId();
        log.info("Create payment intent request [userId={}]", userId);

        try {
            if (requestBody.get("orderId") == null) {
                return ResponseEntity.badRequest().body(ApiResponse.badRequest(ORDER_ID_REQUIRED));
            }
            int orderId = Integer.parseInt(requestBody.get("orderId").toString());

            GetOrderByIdResponse orderResponse = fetchOrder(orderId, userId);
            if (orderResponse == null || !orderResponse.getSuccess()) {
                return ResponseEntity.badRequest().body(ApiResponse.badRequest(
                    orderResponse != null ? orderResponse.getMessage() : "Failed to fetch order"));
            }

            OrderDetail order = orderResponse.getOrder();
            if (order.getBuyerId() != userId) {
                log.warn("Payment attempt by someone other than the buyer [userId={}, orderId={}]", userId, orderId);
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiResponse.forbidden(ORDER_NOT_PAYABLE));
            }
            if (ServiceConstants.PAYMENT_STATUS_COMPLETED.equals(order.getPaymentStatus())) {
                return conflict(ALREADY_PAID);
            }
            if (ServiceConstants.ORDER_STATUS_CANCELLED.equals(order.getStatus())) {
                return conflict(ORDER_CANCELLED);
            }

            // Reuse the order's open payment, so reloading the page cannot lead to paying twice
            PaymentIntent paymentIntent = findExistingIntent(order);
            if (paymentIntent != null) {
                boolean matches = stripeService.matchesOrder(paymentIntent, order.getAmount(), orderId, userId);
                switch (paymentIntent.getStatus()) {
                    case "succeeded" -> {
                        if (!matches) {
                            log.error("Order has a succeeded payment that does not match it [orderId={}, paymentIntentId={}]",
                                orderId, paymentIntent.getId());
                            return conflict(PAYMENT_MISMATCH);
                        }
                        // Paid, but the confirmation never reached us: record it now
                        ConfirmPaymentResponse confirmed = recordPayment(orderId, userId, paymentIntent.getId());
                        return conflict(confirmed != null && confirmed.getSuccess() ? ALREADY_PAID : PAYMENT_IN_PROGRESS);
                    }
                    case "processing" -> {
                        return conflict(PAYMENT_IN_PROGRESS);
                    }
                    case "canceled" -> paymentIntent = null;
                    default -> {
                        if (!matches) {
                            paymentIntent = null;
                        }
                    }
                }
            }
            if (paymentIntent == null) {
                paymentIntent = stripeService.createPaymentIntent(order.getAmount(), orderId, userId,
                    idempotencyKey(order));
            }

            UpdateOrderPaymentIntentRequest.Builder updateRequest = UpdateOrderPaymentIntentRequest.newBuilder()
                .setOrderId(orderId)
                .setUserId(userId)
                .setStripePaymentIntentId(paymentIntent.getId())
                .setPaymentStatus("pending");
            Object shippingAddress = requestBody.get("shippingAddress");
            if (shippingAddress != null && !shippingAddress.toString().isBlank()) {
                updateRequest.setShippingAddress(shippingAddress.toString());
            }

            // Without this link the payment could never be confirmed, so do not let the buyer pay
            UpdateOrderPaymentIntentResponse updateResponse =
                bidderGrpcClient.updateOrderPaymentIntent(updateRequest.build()).block(GRPC_TIMEOUT);
            if (updateResponse == null || !updateResponse.getSuccess()) {
                log.error("Failed to link payment intent to order [userId={}, orderId={}]", userId, orderId);
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiResponse.internalServerError("Failed to create payment intent"));
            }

            Map<String, Object> responseData = new HashMap<>();
            responseData.put("clientSecret", paymentIntent.getClientSecret());
            responseData.put("paymentIntentId", paymentIntent.getId());
            responseData.put("amount", order.getAmount());
            responseData.put("currency", StripeService.CURRENCY);
            responseData.put("orderId", orderId);

            log.info("Payment intent ready [userId={}, paymentIntentId={}, orderId={}]",
                userId, paymentIntent.getId(), orderId);
            return ResponseEntity.ok(ApiResponse.ok(responseData));

        } catch (StripeException e) {
            log.error("Stripe error creating payment intent [userId={}]: {}", userId, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.internalServerError("Failed to create payment intent: " + ClientMessage.of(e)));
        } catch (NumberFormatException e) {
            log.error("Invalid number format in request [userId={}]: {}", userId, e.getMessage(), e);
            return ResponseEntity.badRequest()
                .body(ApiResponse.badRequest("Invalid number format: " + ClientMessage.of(e)));
        } catch (Exception e) {
            log.error("Error creating payment intent [userId={}]: {}", userId, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.internalServerError("Failed to create payment intent: " + ClientMessage.of(e)));
        }
    }
    
    @PostMapping("/confirm-payment")
    @Operation(summary = "Confirm payment", description = "Confirm a successful payment and update order status. Requires authentication.")
    public ResponseEntity<ApiResponse<Map<String, Object>>> confirmPayment(
            @RequestBody Map<String, Object> requestBody) {

        int userId = getUserId();
        log.info("Confirm payment request [userId={}]", userId);

        try {
            // Extract parameters
            Integer orderId = null;
            String paymentIntentId = null;

            if (requestBody.containsKey("orderId")) {
                Object orderIdObj = requestBody.get("orderId");
                if (orderIdObj != null) {
                    orderId = Integer.parseInt(orderIdObj.toString());
                }
            }

            if (requestBody.containsKey("paymentIntentId")) {
                Object paymentIntentIdObj = requestBody.get("paymentIntentId");
                if (paymentIntentIdObj != null) {
                    paymentIntentId = paymentIntentIdObj.toString();
                }
            }

            // Validate input
            if (orderId == null) {
                log.warn("Missing orderId [userId={}]", userId);
                return ResponseEntity.badRequest().body(ApiResponse.badRequest(ORDER_ID_REQUIRED));
            }

            if (paymentIntentId == null || paymentIntentId.trim().isEmpty()) {
                log.warn("Missing paymentIntentId [userId={}]", userId);
                return ResponseEntity.badRequest().body(ApiResponse.badRequest(PAYMENT_INTENT_ID_REQUIRED));
            }

            // Ask Stripe whether the money arrived: the client's word is not proof of payment
            GetOrderByIdResponse orderResponse = fetchOrder(orderId, userId);
            if (orderResponse == null || !orderResponse.getSuccess()) {
                return ResponseEntity.badRequest().body(ApiResponse.badRequest(
                    orderResponse != null ? orderResponse.getMessage() : "Failed to fetch order"));
            }

            PaymentIntent paymentIntent = stripeService.retrievePaymentIntent(paymentIntentId);
            if (!stripeService.matchesOrder(paymentIntent, orderResponse.getOrder().getAmount(), orderId, userId)) {
                log.warn("Payment intent does not match the order [userId={}, orderId={}, paymentIntentId={}]",
                    userId, orderId, paymentIntentId);
                return ResponseEntity.badRequest().body(ApiResponse.badRequest(PAYMENT_MISMATCH));
            }
            if (!"succeeded".equals(paymentIntent.getStatus())) {
                log.warn("Payment is not complete [userId={}, orderId={}, status={}]",
                    userId, orderId, paymentIntent.getStatus());
                return ResponseEntity.badRequest().body(ApiResponse.badRequest("The payment has not been completed"));
            }

            // Confirm payment
            ConfirmPaymentResponse grpcResponse = recordPayment(orderId, userId, paymentIntentId);

            if (grpcResponse == null || !grpcResponse.getSuccess()) {
                log.warn("Failed to confirm payment [userId={}, orderId={}, message={}]", userId, orderId,
                    grpcResponse != null ? grpcResponse.getMessage() : "null response");
                String message = grpcResponse != null ? grpcResponse.getMessage() : "Failed to confirm payment";
                return ResponseEntity.badRequest().body(ApiResponse.badRequest(message));
            }

            // Build response
            Map<String, Object> orderData = new HashMap<>();
            orderData.put("id", grpcResponse.getOrder().getId());
            orderData.put("paymentStatus", grpcResponse.getOrder().getPaymentStatus());

            Map<String, Object> responseData = new HashMap<>();
            responseData.put("order", orderData);

            log.info("Payment confirmed successfully [userId={}, orderId={}, paymentIntentId={}]", userId, orderId, paymentIntentId);
            return ResponseEntity.ok(ApiResponse.ok(responseData));

        } catch (StripeException e) {
            log.error("Stripe error confirming payment [userId={}]: {}", userId, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(ApiResponse.error(HttpStatus.BAD_GATEWAY.value(), "Could not verify the payment. Try again shortly."));
        } catch (NumberFormatException e) {
            log.error("Invalid number format in request [userId={}]: {}", userId, e.getMessage(), e);
            return ResponseEntity.badRequest()
                .body(ApiResponse.badRequest("Invalid number format: " + ClientMessage.of(e)));
        } catch (Exception e) {
            log.error("Error confirming payment [userId={}]: {}", userId, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.internalServerError("Failed to confirm payment: " + ClientMessage.of(e)));
        }
    }

    /**
     * Payments confirmed by Stripe itself, so an order is marked paid even if the
     * buyer closes the page right after paying. Stripe repeats a delivery until it
     * gets a 2xx answer, so every step here can run more than once.
     */
    @PostMapping("/webhooks/stripe")
    @Operation(summary = "Stripe webhook", description = "Called by Stripe. Authenticated by the Stripe-Signature header.")
    public ResponseEntity<Void> stripeWebhook(@RequestBody String payload,
                                              @RequestHeader("Stripe-Signature") String signature) {
        Optional<String> succeededPayment;
        try {
            succeededPayment = stripeService.verifySucceededPayment(payload, signature);
        } catch (SignatureVerificationException e) {
            log.warn("Rejected a Stripe webhook: {}", e.getMessage());
            return ResponseEntity.badRequest().build();
        } catch (IllegalStateException e) {
            log.error("Stripe webhook received but not configured: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        if (succeededPayment.isEmpty()) {
            return ResponseEntity.ok().build(); // An event we do not need
        }

        try {
            return recordWebhookPayment(succeededPayment.get())
                ? ResponseEntity.ok().build()
                : ResponseEntity.internalServerError().build();
        } catch (StripeException | RuntimeException e) {
            log.error("Stripe webhook failed, Stripe will retry [paymentIntentId={}]", succeededPayment.get(), e);
            return ResponseEntity.internalServerError().build();
        }
    }

    /** @return false if Stripe should send the event again */
    private boolean recordWebhookPayment(String paymentIntentId) throws StripeException {
        PaymentIntent paymentIntent = stripeService.retrievePaymentIntent(paymentIntentId);
        Map<String, String> metadata = paymentIntent.getMetadata();
        if (metadata == null || metadata.get("orderId") == null || metadata.get("userId") == null) {
            log.warn("Ignoring a payment that is not for an order [paymentIntentId={}]", paymentIntentId);
            return true;
        }
        int orderId = Integer.parseInt(metadata.get("orderId"));
        int buyerId = Integer.parseInt(metadata.get("userId"));

        GetOrderByIdResponse response = fetchOrder(orderId, buyerId);
        if (response == null || !response.getSuccess()) {
            return false;
        }
        OrderDetail order = response.getOrder();
        if (ServiceConstants.PAYMENT_STATUS_COMPLETED.equals(order.getPaymentStatus())
                && paymentIntentId.equals(order.getStripePaymentIntentId())) {
            return true;
        }
        if (!"succeeded".equals(paymentIntent.getStatus())
                || !paymentIntentId.equals(order.getStripePaymentIntentId())
                || !stripeService.matchesOrder(paymentIntent, order.getAmount(), orderId, buyerId)) {
            // Retrying cannot fix this. The money may have to be refunded by hand
            log.error("Stripe payment does not match its order [orderId={}, paymentIntentId={}]", orderId, paymentIntentId);
            return true;
        }
        ConfirmPaymentResponse confirmed = recordPayment(orderId, buyerId, paymentIntentId);
        return confirmed != null && confirmed.getSuccess();
    }

    private GetOrderByIdResponse fetchOrder(int orderId, int userId) {
        return bidderGrpcClient.getOrderById(
            GetOrderByIdRequest.newBuilder().setOrderId(orderId).setUserId(userId).build()).block(GRPC_TIMEOUT);
    }

    private ConfirmPaymentResponse recordPayment(int orderId, int userId, String paymentIntentId) {
        return bidderGrpcClient.confirmPayment(ConfirmPaymentRequest.newBuilder()
            .setOrderId(orderId)
            .setUserId(userId)
            .setPaymentIntentId(paymentIntentId)
            .build()).block(GRPC_TIMEOUT);
    }

    /**
     * The same for two tabs that start paying at once, so both get the same payment. Another one
     * when the payment before it was cancelled, because Stripe would answer with that one again.
     */
    private static String idempotencyKey(OrderDetail order) {
        return String.join("-", "order", String.valueOf(order.getId()), String.valueOf(order.getCreatedAt()),
            String.valueOf(StripeService.toStripeAmount(order.getAmount())), "after", order.getStripePaymentIntentId());
    }

    private PaymentIntent findExistingIntent(OrderDetail order) throws StripeException {
        if (order.getStripePaymentIntentId().isBlank()) {
            return null;
        }
        try {
            return stripeService.retrievePaymentIntent(order.getStripePaymentIntentId());
        } catch (InvalidRequestException e) {
            // Unknown to this Stripe account, so it cannot have been paid here
            log.warn("Order refers to an unknown payment intent [orderId={}]: {}", order.getId(), e.getMessage());
            return null;
        }
    }

    private ResponseEntity<ApiResponse<Map<String, Object>>> conflict(String message) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiResponse.conflict(message));
    }
}
