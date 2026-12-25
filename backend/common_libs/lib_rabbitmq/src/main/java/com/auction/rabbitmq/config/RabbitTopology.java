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
            .then(sender.declare(QueueSpecification.queue(MAIL_DEAD_QUEUE).durable(true)))
            .then(sender.declare(QueueSpecification.queue(MAIL_QUEUE).durable(true).arguments(Map.of(
                "x-dead-letter-exchange", "",
                "x-dead-letter-routing-key", MAIL_DEAD_QUEUE))))
            .then(sender.bind(BindingSpecification.binding(EVENTS_EXCHANGE, MAIL_PREFIX + "#", MAIL_QUEUE)))
            .then());
    }
}
