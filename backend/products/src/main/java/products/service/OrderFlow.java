package products.service;

import java.util.Map;
import java.util.Set;

import com.auction.constants.ServiceConstants;

/** Which step of an order may follow which. The seller's order page offers the same steps. */
final class OrderFlow {
    private static final Map<String, Set<String>> NEXT = Map.of(
        ServiceConstants.ORDER_STATUS_PENDING,
            Set.of(ServiceConstants.ORDER_STATUS_PROCESSING, ServiceConstants.ORDER_STATUS_CANCELLED),
        ServiceConstants.ORDER_STATUS_PROCESSING,
            Set.of(ServiceConstants.ORDER_STATUS_SHIPPED, ServiceConstants.ORDER_STATUS_CANCELLED),
        ServiceConstants.ORDER_STATUS_SHIPPED,
            Set.of(ServiceConstants.ORDER_STATUS_DELIVERED));

    private OrderFlow() {
    }

    /** @return why the step is not allowed, or null if it is */
    static String refusal(String from, String to, String paymentStatus) {
        if (!NEXT.getOrDefault(from, Set.of()).contains(to)) {
            return "An order cannot go from " + from + " to " + to;
        }
        boolean paid = ServiceConstants.PAYMENT_STATUS_COMPLETED.equals(paymentStatus);
        return switch (to) {
            case ServiceConstants.ORDER_STATUS_SHIPPED, ServiceConstants.ORDER_STATUS_DELIVERED ->
                paid ? null : "The buyer has not paid for this order yet";
            // Nothing pays the buyer back, so the money would be gone without a trace
            case ServiceConstants.ORDER_STATUS_CANCELLED ->
                paid ? "This order is paid, so it can only be cancelled together with a refund. Contact support" : null;
            default -> null;
        };
    }
}
