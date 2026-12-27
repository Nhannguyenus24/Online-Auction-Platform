package products.service;

import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import com.auction.entities.msg.EventType;
import com.auction.entities.msg.RabbitMessage;
import com.auction.rabbitmq.config.RabbitTopology;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import products.repository.OutboxRepository;
import reactor.core.publisher.Mono;

/**
 * Records messages in the database instead of sending them. Called inside the
 * transaction that causes them, a message exists exactly when the change does.
 * {@link OutboxRelay} sends them.
 */
@Component
public class Outbox {
    private final OutboxRepository repository;
    private final ObjectMapper json;

    public Outbox(OutboxRepository repository, @Qualifier("rabbitMqObjectMapper") ObjectMapper json) {
        this.repository = repository;
        this.json = json;
    }

    /** Queue an email to a user. */
    Mono<Void> mail(EventType type, int userId, Map<String, String> payload) {
        RabbitMessage message = RabbitMessage.builder()
            .eventType(type)
            .userId(String.valueOf(userId))
            .payload(payload)
            .build();
        return add(message.getEventId(), RabbitTopology.mailKey(type), message);
    }

    /** Queue an event for other services. */
    Mono<Void> event(String routingKey, Object event) {
        return add(UUID.randomUUID().toString(), routingKey, event);
    }

    private Mono<Void> add(String eventId, String routingKey, Object message) {
        try {
            return repository.insert(eventId, routingKey, json.writeValueAsString(message));
        } catch (JsonProcessingException e) {
            return Mono.error(e);
        }
    }
}
