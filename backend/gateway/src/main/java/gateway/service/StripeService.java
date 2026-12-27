package gateway.service;

import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.stripe.Stripe;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;
import com.stripe.net.RequestOptions;
import com.stripe.net.Webhook;
import com.stripe.param.PaymentIntentCreateParams;

import jakarta.annotation.PostConstruct;

@Service
public class StripeService {
    /**
     * Every price on the platform is in VND. Stripe treats VND as a zero-decimal
     * currency: the amount is sent in dong, not multiplied by 100.
     */
    public static final String CURRENCY = "vnd";

    private static final long WEBHOOK_TOLERANCE_SECONDS = 300;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Logger log = LoggerFactory.getLogger(StripeService.class);
    
    @Value("${stripe.secret.key}")
    private String stripeSecretKey;

    /** Signing secret of the webhook endpoint; without it no webhook is accepted. */
    @Value("${stripe.webhook.secret:}")
    private String webhookSecret;
    
    @PostConstruct
    public void init() {
        Stripe.apiKey = stripeSecretKey;
        // By default a call may take 80 seconds, with the buyer and a thread waiting
        Stripe.setConnectTimeout(5_000);
        Stripe.setReadTimeout(20_000);
        Stripe.setMaxNetworkRetries(2);
        log.info("Stripe service initialized with API key (length: {})", 
            stripeSecretKey != null ? stripeSecretKey.length() : 0);
    }
    
    public static long toStripeAmount(double amount) {
        return Math.round(amount);
    }

    /**
     * Create a Stripe PaymentIntent for an order
     * @param amount the order amount in VND
     * @param orderId the order ID, stored in the metadata
     * @param userId the buyer's ID, stored in the metadata
     * @return the created PaymentIntent
     * @throws StripeException if Stripe API call fails
     */
    public PaymentIntent createPaymentIntent(double amount, int orderId, int userId, String idempotencyKey) throws StripeException {
        PaymentIntentCreateParams params = PaymentIntentCreateParams.builder()
            .setAmount(toStripeAmount(amount))
            .setCurrency(CURRENCY)
            .setAutomaticPaymentMethods(
                PaymentIntentCreateParams.AutomaticPaymentMethods.builder()
                    .setEnabled(true)
                    .build())
            .putMetadata("userId", String.valueOf(userId))
            .putMetadata("orderId", String.valueOf(orderId))
            .build();

        PaymentIntent paymentIntent = PaymentIntent.create(params,
            RequestOptions.builder().setIdempotencyKey(idempotencyKey).build());

        log.info("Stripe payment intent created - paymentIntentId: {}, orderId: {}, userId: {}, amount: {} {}",
            paymentIntent.getId(), orderId, userId, amount, CURRENCY);

        return paymentIntent;
    }

    /** Whether a PaymentIntent is for exactly this order: same buyer, amount and currency. */
    public boolean matchesOrder(PaymentIntent intent, double amount, int orderId, int userId) {
        Map<String, String> metadata = intent.getMetadata();
        return metadata != null
            && String.valueOf(orderId).equals(metadata.get("orderId"))
            && String.valueOf(userId).equals(metadata.get("userId"))
            && CURRENCY.equalsIgnoreCase(intent.getCurrency())
            && Long.valueOf(toStripeAmount(amount)).equals(intent.getAmount());
    }

    /**
     * Retrieve a Stripe PaymentIntent by ID
     * @param paymentIntentId the Stripe payment intent ID
     * @return the PaymentIntent
     * @throws StripeException if Stripe API call fails
     */
    public PaymentIntent retrievePaymentIntent(String paymentIntentId) throws StripeException {
        log.info("Retrieving Stripe payment intent - paymentIntentId: {}", paymentIntentId);
        return PaymentIntent.retrieve(paymentIntentId);
    }

    /**
     * Check that a webhook call comes from Stripe.
     * @return the id of the payment that succeeded, or empty for any other event
     * @throws SignatureVerificationException if it was not signed by Stripe or is too old
     */
    public Optional<String> verifySucceededPayment(String payload, String signature)
            throws SignatureVerificationException {
        if (webhookSecret == null || webhookSecret.isBlank()) {
            throw new IllegalStateException("STRIPE_WEBHOOK_SECRET is not set");
        }
        Webhook.Signature.verifyHeader(payload, signature, webhookSecret, WEBHOOK_TOLERANCE_SECONDS);
        try {
            // Read as plain JSON: the SDK only maps events of its own API version
            JsonNode event = JSON.readTree(payload);
            return "payment_intent.succeeded".equals(event.path("type").asText())
                ? Optional.of(event.at("/data/object/id").asText())
                : Optional.empty();
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Stripe sent invalid JSON", e);
        }
    }

    /** Make sure nobody can pay any more. Fails if the payment went through already. */
    public void cancelPaymentIntent(String paymentIntentId) throws StripeException {
        PaymentIntent.retrieve(paymentIntentId).cancel();
        log.info("Stripe payment intent cancelled - paymentIntentId: {}", paymentIntentId);
    }
}
