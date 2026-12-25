package gateway.live;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import gateway.config.ClientAddress;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;

@RestController
public class LivePriceController {
    private final LivePrices prices;

    public LivePriceController(LivePrices prices) {
        this.prices = prices;
    }

    @Operation(summary = "Watch the price of a product",
        description = "Server-sent events named 'price' with productId, currentPrice, nextMinBid, bidsCount, "
            + "endsAt (epoch seconds) and status")
    @GetMapping(path = "/api/guest/products/{id}/live", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> watch(@PathVariable int id, HttpServletRequest request) {
        SseEmitter stream = prices.watch(id, ClientAddress.of(request));
        if (stream == null) {
            // A browser does not retry after an error status; the page then asks from time to time
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        return ResponseEntity.ok()
            .header("Cache-Control", "no-store")
            .header("X-Accel-Buffering", "no") // nginx would hold the events back
            .body(stream);
    }
}
