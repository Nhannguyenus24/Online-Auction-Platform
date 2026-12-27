package products.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OrderFlowTest {

    @ParameterizedTest
    @CsvSource({
        "pending, processing, pending, true",
        "pending, cancelled, pending, true",
        "processing, cancelled, , true",
        "processing, shipped, completed, true",
        "shipped, delivered, completed, true",
        "pending, shipped, completed, false",
        "processing, shipped, pending, false",
        "shipped, delivered, , false",
        "pending, cancelled, completed, false",
        "processing, cancelled, completed, false",
        "shipped, cancelled, pending, false",
        "delivered, pending, completed, false",
        "cancelled, processing, pending, false",
        "pending, pending, pending, false"
    })
    void onlyTheNextStepIsAllowed(String from, String to, String payment, boolean allowed) {
        assertEquals(allowed, OrderFlow.refusal(from, to, payment) == null);
    }
}
