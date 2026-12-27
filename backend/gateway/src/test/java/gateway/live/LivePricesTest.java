package gateway.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class LivePricesTest {

    private static LivePrices prices(int total, int perAddress) {
        return new LivePrices(new ObjectMapper(), new SimpleMeterRegistry(), total, perAddress);
    }

    @Test
    void oneAddressCannotTakeAllConnections() {
        LivePrices prices = prices(100, 2);
        assertNotNull(prices.watch(1, "10.0.0.1"));
        assertNotNull(prices.watch(2, "10.0.0.1"));
        assertNull(prices.watch(1, "10.0.0.1"));
        assertNotNull(prices.watch(1, "10.0.0.2"));
        assertEquals(3, prices.connections());
    }

    @Test
    void refusedConnectionsAreNotCounted() {
        LivePrices prices = prices(1, 5);
        assertNotNull(prices.watch(1, "10.0.0.1"));
        for (int i = 0; i < 10; i++) {
            assertNull(prices.watch(1, "10.0.0.2"));
        }
        assertEquals(1, prices.connections());
    }

    @Test
    void aBrowserThatLeftGivesItsPlaceBack() {
        LivePrices prices = prices(1, 1);
        prices.watch(1, "10.0.0.1").complete();
        prices.heartbeat();
        assertEquals(0, prices.connections());
        assertNotNull(prices.watch(1, "10.0.0.1"));
    }

    @Test
    void anUnreadableEventIsIgnored() {
        prices(1, 1).onPriceChanged(new Message("{".getBytes()));
    }
}
