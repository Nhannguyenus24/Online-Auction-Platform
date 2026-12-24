package gateway.service;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.stripe.Stripe;
import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;
import com.stripe.param.PaymentIntentCreateParams;

import jakarta.annotation.PostConstruct;

@Service
public class StripeService {
    /**
     * Every price on the platform is in VND. Stripe treats VND as a zero-decimal
     * currency: the amount is sent in dong, not multiplied by 100.
     */
    public static final String CURRENCY = "vnd";

    private static final Logger log = LoggerFactory.getLogger(StripeService.class);
    
    @Value("${stripe.secret.key}")
    private String stripeSecretKey;
    
    @PostConstruct
    public void init() {
        Stripe.apiKey = stripeSecretKey;
        log.info("Stripe service initialized with API key (length: {})", 
            stripeSecretKey != null ? stripeSecretKey.length() : 0);
    }
    
    static long toStripeAmount(double amount) {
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
    public PaymentIntent createPaymentIntent(double amount, int orderId, int userId) throws StripeException {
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

        PaymentIntent paymentIntent = PaymentIntent.create(params);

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
}
