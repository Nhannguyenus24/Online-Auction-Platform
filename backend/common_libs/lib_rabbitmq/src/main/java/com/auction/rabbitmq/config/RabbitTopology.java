package com.auction.rabbitmq.config;

import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Component;

import reactor.core.publisher.Mono;
import reactor.rabbitmq.BindingSpecification;
import reactor.rabbitmq.ExchangeSpecification;
import reactor.rabbitmq.QueueSpecification;
import reactor.rabbitmq.Sender;

/**
 * Exchanges and queues shared by all services. Producers and consumers both
 * declare them, so the start order does not matter and no message is dropped
 * for want of a queue.
 */
@Component
public class RabbitTopology {
    public static final String EVENTS_EXCHANGE = "auction.events";
    public static final String MAIL_QUEUE = "notification.mail";
    /** Messages the notification service gave up on. Anything in here needs a human. */
    public static final String MAIL_DEAD_QUEUE = "notification.mail.dead";
    /** Routing keys. Every gateway binds a queue of its own to the price, see LivePrices there. */
    public static final String PRICE_CHANGED = "price.changed";
    public static final String ORDER_CREATED = "order.created";
    /** Read by the chat service, which declares the same queues. */
    public static final String CHAT_ORDERS_QUEUE = "chat.orders";
    public static final String CHAT_ORDERS_DEAD_QUEUE = "chat.orders.dead";
    private static final String MAIL_PREFIX = "mail.";

    private final Sender sender;

    public RabbitTopology(Sender sender) {
        this.sender = sender;
    }

    /** Routing key of an email request, for example {@code mail.task_send_mail_otp}. */
    public static String mailKey(Enum<?> eventType) {
        return MAIL_PREFIX + eventType.name().toLowerCase(Locale.ROOT);
    }

    /** Create whatever is missing. Safe to repeat. */
    public Mono<Void> declare() {
        return Mono.defer(() -> sender
            .declare(ExchangeSpecification.exchange(EVENTS_EXCHANGE).type("topic").durable(true))
            .then(queue(MAIL_QUEUE, MAIL_DEAD_QUEUE, MAIL_PREFIX + "#"))
            .then(queue(CHAT_ORDERS_QUEUE, CHAT_ORDERS_DEAD_QUEUE, ORDER_CREATED)));
    }

    private Mono<Void> queue(String name, String deadQueue, String routingKey) {
        return sender.declare(QueueSpecification.queue(deadQueue).durable(true))
            .then(sender.declare(QueueSpecification.queue(name).durable(true).arguments(Map.of(
                "x-dead-letter-exchange", "",
                "x-dead-letter-routing-key", deadQueue))))
            .then(sender.bind(BindingSpecification.binding(EVENTS_EXCHANGE, routingKey, name)))
            .then();
    }
}
