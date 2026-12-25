package notification;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.testcontainers.containers.RabbitMQContainer;

import com.auction.entities.msg.EventType;
import com.auction.entities.msg.RabbitMessage;
import com.auction.rabbitmq.config.RabbitMQConfig;
import com.auction.rabbitmq.config.RabbitTopology;
import com.auction.rabbitmq.services.ReactiveRabbitConsumer;
import com.auction.rabbitmq.services.ReactiveRabbitProducer;
import com.auction.rabbitmq.services.impl.ReactiveRabbitConsumerImpl;
import com.auction.rabbitmq.services.impl.ReactiveRabbitProducerImpl;

import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.rabbitmq.Receiver;

/** Delivery guarantees of the mail queue, on a real RabbitMQ. */
class MailQueueTest {

    @Test
    void messagesAreRetriedAndThenKeptInTheDeadLetterQueue() {
        try (RabbitMQContainer broker = new RabbitMQContainer("rabbitmq:3.13-management-alpine")) {
            broker.start();
            new ApplicationContextRunner()
                .withUserConfiguration(RabbitMQConfig.class, RabbitTopology.class,
                    ReactiveRabbitProducerImpl.class, ReactiveRabbitConsumerImpl.class)
                .withInitializer(context -> context.getBeanFactory()
                    .setConversionService(ApplicationConversionService.getSharedInstance()))
                .withPropertyValues("spring.rabbitmq.host=" + broker.getHost(),
                    "spring.rabbitmq.port=" + broker.getAmqpPort(),
                    "rabbitmq.consumer.max-retries=2", "rabbitmq.consumer.retry-backoff=10ms")
                .run(context -> {
                    ReactiveRabbitProducer producer = context.getBean(ReactiveRabbitProducer.class);
                    List<String> handled = new CopyOnWriteArrayList<>();
                    AtomicInteger flaky = new AtomicInteger(), broken = new AtomicInteger();

                    // Published before anyone listens: the queue must already exist
                    // One after the other without blocking in between, like the outbox relay does
                    Flux.just("fine", "flaky", "broken").index()
                        .concatMap(item -> producer.publish("mail.test", "" + (item.getT1() + 1), message(item.getT2())))
                        .then().block(Duration.ofSeconds(10));
                    producer.publishJson("mail.test", "4", "not json").block();

                    Disposable consumer = context.getBean(ReactiveRabbitConsumer.class)
                        .consume(RabbitTopology.MAIL_QUEUE, RabbitMessage.class, message -> switch (message.getUserId()) {
                            case "flaky" -> flaky.incrementAndGet() < 3
                                ? Mono.error(new IllegalStateException("smtp")) : done(handled, message);
                            case "broken" -> {
                                broken.incrementAndGet();
                                yield Mono.error(new IllegalStateException("smtp"));
                            }
                            default -> done(handled, message);
                        }).subscribe();

                    List<String> dead = new CopyOnWriteArrayList<>();
                    context.getBean(Receiver.class).consumeAutoAck(RabbitTopology.MAIL_DEAD_QUEUE)
                        .subscribe(delivery -> dead.add(delivery.getProperties().getMessageId()));

                    await(() -> handled.size() == 2 && dead.size() == 2);
                    assertEquals(List.of("fine", "flaky"), handled.stream().sorted().toList());
                    assertEquals(List.of("3", "4"), dead.stream().sorted().toList());
                    assertEquals(3, broken.get()); // the first try and two retries
                    consumer.dispose();
                });
        }
    }

    private static RabbitMessage message(String userId) {
        return RabbitMessage.builder().eventType(EventType.TASK_SEND_MAIL_OUTBID).userId(userId).build();
    }

    private static Mono<Void> done(List<String> handled, RabbitMessage message) {
        return Mono.fromRunnable(() -> handled.add(message.getUserId()));
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(50);
        }
    }
}
