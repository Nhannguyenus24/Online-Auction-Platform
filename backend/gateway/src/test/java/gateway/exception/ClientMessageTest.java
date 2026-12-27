package gateway.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.grpc.Status;

class ClientMessageTest {

    @Test
    void aRefusalSaysWhy() {
        var refusal = Status.INVALID_ARGUMENT.withDescription("Bid too low").asRuntimeException();
        assertEquals("Bid too low", ClientMessage.of(refusal));
        assertEquals("Bid too low", ClientMessage.of(new RuntimeException("Failed: " + refusal, refusal)));
        assertEquals("Wrong code", ClientMessage.of(new IllegalArgumentException("Wrong code")));
        assertTrue(ClientMessage.isRefusal(refusal));
    }

    @Test
    void aFailureShowsNothingOfOurInsides() {
        for (Throwable failure : new Throwable[] {
            Status.UNAVAILABLE.withDescription("user-service/10.0.0.3:9090").asRuntimeException(),
            Status.INTERNAL.withDescription("Table 'auction.users'").asRuntimeException(),
            new RuntimeException("jdbc:mysql://db")}) {
            assertEquals(ClientMessage.TRY_AGAIN, ClientMessage.of(failure));
            assertFalse(ClientMessage.isRefusal(failure));
        }
    }
}
