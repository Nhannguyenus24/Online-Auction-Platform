package gateway.live;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.ExchangeTypes;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.Argument;
import org.springframework.amqp.rabbit.annotation.Exchange;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.QueueBinding;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import io.micrometer.core.instrument.MeterRegistry;

/**
 * Sends the price of an auction to everybody who is looking at it. Every gateway
 * has a queue of its own that disappears with it, so each one hears every change.
 * A browser that missed one, for example while it reconnects, asks for the product.
 */
@Component
public class LivePrices {
    private static final Logger log = LoggerFactory.getLogger(LivePrices.class);
    /** Browsers reconnect by themselves, this only clears connections nobody closed. */
    private static final long LIFETIME_MS = 30 * 60 * 1000L;

    private record Watcher(int productId, String address, SseEmitter emitter) {}

    private final Map<Integer, Set<Watcher>> watchers = new ConcurrentHashMap<>();
    private final Map<String, Integer> perAddress = new ConcurrentHashMap<>();
    private final AtomicInteger connections = new AtomicInteger();
    private final ObjectMapper json;
    private final int maxConnections;
    private final int maxPerAddress;

    public LivePrices(ObjectMapper json, MeterRegistry metrics,
                      @Value("${live-prices.max-connections:5000}") int maxConnections,
                      @Value("${live-prices.max-per-address:30}") int maxPerAddress) {
        this.json = json;
        this.maxConnections = maxConnections;
        this.maxPerAddress = maxPerAddress;
        metrics.gauge("live.price.watchers", connections);
    }

    /** @return the stream, or null if there are too many already */
    SseEmitter watch(int productId, String address) {
        boolean roomForAddress = perAddress.merge(address, 1, Integer::sum) <= maxPerAddress;
        boolean room = connections.incrementAndGet() <= maxConnections;
        if (!room || !roomForAddress) {
            leave(address);
            return null;
        }
        Watcher watcher = new Watcher(productId, address, new SseEmitter(LIFETIME_MS));
        watcher.emitter().onCompletion(() -> remove(watcher));
        watcher.emitter().onTimeout(watcher.emitter()::complete);
        watchers.compute(productId, (id, others) -> {
            Set<Watcher> all = others == null ? ConcurrentHashMap.newKeySet() : others;
            all.add(watcher);
            return all;
        });
        // Sends the headers now, so the browser knows it is connected
        send(watcher, SseEmitter.event().comment("watching"));
        return watcher.emitter();
    }

    @RabbitListener(bindings = @QueueBinding(
        exchange = @Exchange(name = "auction.events", type = ExchangeTypes.TOPIC),
        key = "price.changed",
        value = @Queue(exclusive = "true", autoDelete = "true",
            arguments = @Argument(name = "x-max-length", value = "10000", type = "java.lang.Integer"))))
    void onPriceChanged(Message message) {
        try {
            JsonNode change = json.readTree(message.getBody());
            Set<Watcher> interested = watchers.getOrDefault(change.path("productId").asInt(), Set.of());
            for (Watcher watcher : interested) {
                send(watcher, SseEmitter.event().name("price").data(change.toString(), MediaType.APPLICATION_JSON));
            }
        } catch (JacksonException e) {
            log.warn("Ignoring an unreadable price event: {}", e.getMessage());
        }
    }

    /** Keeps proxies from closing quiet connections, and finds the browsers that are gone. */
    @Scheduled(fixedDelayString = "PT20S")
    void heartbeat() {
        watchers.values().forEach(all -> all.forEach(watcher -> send(watcher, SseEmitter.event().comment("still here"))));
    }

    /** Otherwise a shutdown waits for browsers that never hang up. They reconnect to another gateway. */
    @EventListener(ContextClosedEvent.class)
    void disconnectAll() {
        watchers.values().forEach(all -> all.forEach(watcher -> watcher.emitter().complete()));
    }

    int connections() {
        return connections.get();
    }

    private void send(Watcher watcher, SseEmitter.SseEventBuilder event) {
        try {
            watcher.emitter().send(event);
        } catch (IOException | IllegalStateException e) {
            // The browser left. The container then completes the emitter, which removes the watcher
            log.debug("A watcher of product {} is gone", watcher.productId());
            remove(watcher);
        }
    }

    private void remove(Watcher watcher) {
        boolean[] removed = {false};
        watchers.computeIfPresent(watcher.productId(), (id, all) -> {
            removed[0] = all.remove(watcher);
            return all.isEmpty() ? null : all;
        });
        if (removed[0]) {
            leave(watcher.address());
        }
    }

    private void leave(String address) {
        connections.decrementAndGet();
        perAddress.computeIfPresent(address, (key, count) -> count > 1 ? count - 1 : null);
    }
}
