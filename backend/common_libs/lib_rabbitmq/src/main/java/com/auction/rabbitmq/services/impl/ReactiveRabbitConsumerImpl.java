package com.auction.rabbitmq.services.impl;

import java.time.Duration;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.auction.rabbitmq.config.RabbitTopology;
import com.auction.rabbitmq.services.ReactiveRabbitConsumer;
import com.fasterxml.jackson.databind.ObjectMapper;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.rabbitmq.AcknowledgableDelivery;
import reactor.rabbitmq.ConsumeOptions;
import reactor.rabbitmq.Receiver;
import reactor.util.retry.Retry;

@Service
public class ReactiveRabbitConsumerImpl implements ReactiveRabbitConsumer {
    private static final Logger log = LoggerFactory.getLogger(ReactiveRabbitConsumerImpl.class);
    private static final int CONCURRENCY = 8;

    private final Receiver receiver;
    private final RabbitTopology topology;
    private final ObjectMapper rabbitMqObjectMapper;
    private final int maxRetries;
    private final Duration retryBackoff;

    public ReactiveRabbitConsumerImpl(Receiver receiver, RabbitTopology topology,
                                      @Qualifier("rabbitMqObjectMapper") ObjectMapper rabbitMqObjectMapper,
                                      @Value("${rabbitmq.consumer.max-retries:3}") int maxRetries,
                                      @Value("${rabbitmq.consumer.retry-backoff:2s}") Duration retryBackoff) {
        this.receiver = receiver;
        this.topology = topology;
        this.rabbitMqObjectMapper = rabbitMqObjectMapper;
        this.maxRetries = maxRetries;
        this.retryBackoff = retryBackoff;
    }

    @Override
    public <T> Flux<Void> consume(String queueName, Class<T> messageClass, Function<T, Mono<Void>> messageHandler) {
        return topology.declare()
            .thenMany(receiver.consumeManualAck(queueName, new ConsumeOptions().qos(CONCURRENCY)))
            .flatMap(delivery -> handle(queueName, delivery, messageClass, messageHandler), CONCURRENCY);
    }

    private <T> Mono<Void> handle(String queueName, AcknowledgableDelivery delivery, Class<T> messageClass,
                                  Function<T, Mono<Void>> messageHandler) {
        // The body may hold personal data or codes, so only ids and errors are logged
        return Mono.fromCallable(() -> rabbitMqObjectMapper.readValue(delivery.getBody(), messageClass))
            .flatMap(message -> Mono.defer(() -> messageHandler.apply(message))
                .retryWhen(Retry.backoff(maxRetries, retryBackoff)))
            .then(Mono.<Void>fromRunnable(delivery::ack))
            .onErrorResume(e -> {
                log.error("Giving up on message {} from {}, moving it to the dead-letter queue",
                    delivery.getProperties().getMessageId(), queueName, e);
                return Mono.fromRunnable(() -> delivery.nack(false));
            });
    }
}
