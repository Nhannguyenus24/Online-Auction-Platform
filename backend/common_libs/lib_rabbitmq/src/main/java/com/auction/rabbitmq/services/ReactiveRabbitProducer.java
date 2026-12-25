package com.auction.rabbitmq.services;

import reactor.core.publisher.Mono;

/** Publishes to {@link com.auction.rabbitmq.config.RabbitTopology#EVENTS_EXCHANGE}. */
public interface ReactiveRabbitProducer {

    /** Serialize and send a message. Completes once the broker has it, fails otherwise. */
    <T> Mono<Void> publish(String routingKey, String messageId, T message);

    /** Send a message that is already JSON. Completes once the broker has it, fails otherwise. */
    Mono<Void> publishJson(String routingKey, String messageId, String json);
}
