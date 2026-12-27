package gateway.config;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.auction.grpc.GrpcConstants;
import com.auction.grpc.InternalAuth;

import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ConnectivityState;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.MethodDescriptor;
import jakarta.annotation.PreDestroy;

/** One connection per backend service, shared by all clients of that service. */
@Configuration
public class GrpcChannelConfig {
    private static final long UP = Long.MIN_VALUE;

    private final ScheduledExecutorService reconnect = Executors.newSingleThreadScheduledExecutor(
        Thread.ofPlatform().daemon().name("grpc-reconnect").factory());
    private final String token;
    private final long timeoutMs;

    GrpcChannelConfig(@Value("${grpc.internal-token}") String token,
                      @Value("${grpc.client.timeout-ms:10000}") long timeoutMs) {
        this.token = token;
        this.timeoutMs = timeoutMs;
    }

    @Bean(destroyMethod = "shutdown")
    ManagedChannel userChannel(@Value("${grpc.user-service.host:localhost}") String host,
                               @Value("${grpc.user-service.port:9090}") int port) {
        return channel(host, port);
    }

    @Bean(destroyMethod = "shutdown")
    ManagedChannel productsChannel(@Value("${grpc.product-service.host:localhost}") String host,
                                   @Value("${grpc.product-service.port:9091}") int port) {
        return channel(host, port);
    }

    private ManagedChannel channel(String host, int port) {
        AtomicLong downSince = new AtomicLong(UP);
        ManagedChannel channel = ManagedChannelBuilder.forAddress(host, port)
            .usePlaintext()
            // The last one runs first, so failFast can take back that calls wait
            .intercept(failFast(downSince), InternalAuth.client(token, timeoutMs))
            .idleTimeout(GrpcConstants.CHANNEL_IDLE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build();
        // On its own a channel waits up to two minutes between attempts to reconnect
        reconnect.scheduleWithFixedDelay(() -> {
            ConnectivityState state = channel.getState(false);
            if (state == ConnectivityState.READY || state == ConnectivityState.IDLE) {
                downSince.set(UP);
            } else {
                downSince.compareAndSet(UP, System.nanoTime());
            }
            if (state == ConnectivityState.TRANSIENT_FAILURE) {
                channel.resetConnectBackoff();
            }
        }, 1, 1, TimeUnit.SECONDS);
        return channel;
    }

    /**
     * Calls wait for a service that restarts. Once it is down for longer than a call would wait, they
     * fail at once: otherwise they pile up, use every thread of the gateway, and pages that do not
     * need this service stop working too.
     */
    private ClientInterceptor failFast(AtomicLong downSince) {
        return new ClientInterceptor() {
            @Override
            public <Q, R> ClientCall<Q, R> interceptCall(MethodDescriptor<Q, R> method, CallOptions options, Channel next) {
                long since = downSince.get();
                boolean down = since != UP && System.nanoTime() - since > TimeUnit.MILLISECONDS.toNanos(timeoutMs);
                return next.newCall(method, down ? options.withoutWaitForReady() : options);
            }
        };
    }

    @PreDestroy
    void stopReconnecting() {
        reconnect.shutdownNow();
    }
}
