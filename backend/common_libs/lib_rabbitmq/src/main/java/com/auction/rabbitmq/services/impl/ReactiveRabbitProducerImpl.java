package com.auction.rabbitmq.services.impl;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Date;

import org.springframework.amqp.AmqpException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import com.auction.rabbitmq.config.RabbitTopology;
import com.auction.rabbitmq.services.ReactiveRabbitProducer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.AMQP;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.rabbitmq.OutboundMessage;
import reactor.rabbitmq.OutboundMessageResult;
import reactor.rabbitmq.Sender;

@Service
public class ReactiveRabbitProducerImpl implements ReactiveRabbitProducer {
    private static final Duration CONFIRM_TIMEOUT = Duration.ofSeconds(5);
    private static final int PERSISTENT = 2;

    private final Sender sender;
    private final RabbitTopology topology;
    private final ObjectMapper rabbitMqObjectMapper;
    private volatile boolean declared;

    public ReactiveRabbitProducerImpl(Sender sender, RabbitTopology topology,
                                      @Qualifier("rabbitMqObjectMapper") ObjectMapper rabbitMqObjectMapper) {
        this.sender = sender;
        this.topology = topology;
        this.rabbitMqObjectMapper = rabbitMqObjectMapper;
    }

    @Override
    public <T> Mono<Void> publish(String routingKey, String messageId, T message) {
        return Mono.fromCallable(() -> rabbitMqObjectMapper.writeValueAsString(message))
            .flatMap(json -> publishJson(routingKey, messageId, json));
    }

    @Override
    public Mono<Void> publishJson(String routingKey, String messageId, String json) {
        AMQP.BasicProperties properties = new AMQP.BasicProperties.Builder()
            .contentType("application/json")
            .deliveryMode(PERSISTENT)
            .messageId(messageId)
            .timestamp(new Date())
            .build();
        OutboundMessage message = new OutboundMessage(RabbitTopology.EVENTS_EXCHANGE, routingKey, properties,
            json.getBytes(StandardCharsets.UTF_8));

        return Mono.defer(() -> declared ? Mono.empty() : topology.declare().doOnSuccess(done -> declared = true))
            .thenMany(sender.sendWithPublishConfirms(Mono.just(message)))
            .next()
            // A confirm arrives on the RabbitMQ I/O thread. Opening the channel for the next message
            // blocks, and on that thread it would wait for itself, so callers must never run there.
            .subscribeOn(Schedulers.boundedElastic())
            .publishOn(Schedulers.boundedElastic())
            .filter(OutboundMessageResult::isAck)
            .switchIfEmpty(Mono.error(() -> new AmqpException("The broker did not accept message " + messageId)))
            .timeout(CONFIRM_TIMEOUT)
            // The broker may have been reset: declare the topology again next time
            .doOnError(e -> declared = false)
            .then();
    }
}
