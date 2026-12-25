package com.auction.rabbitmq.services;

import java.util.function.Function;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface ReactiveRabbitConsumer {

    /**
     * Handle the messages of a queue. A message is acknowledged after its handler
     * completes. A failing handler is retried a few times; after that, or if the
     * message cannot be parsed, the broker moves it to the dead-letter queue.
     *
     * <p>A message can be delivered more than once, so handlers must tolerate it.
     */
    <T> Flux<Void> consume(String queueName, Class<T> messageClass, Function<T, Mono<Void>> messageHandler);
}
