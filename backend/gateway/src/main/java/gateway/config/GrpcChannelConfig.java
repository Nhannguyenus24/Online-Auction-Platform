package gateway.config;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.auction.grpc.GrpcConstants;
import com.auction.grpc.InternalAuth;

import io.grpc.ConnectivityState;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import jakarta.annotation.PreDestroy;

/** One connection per backend service, shared by all clients of that service. */
@Configuration
public class GrpcChannelConfig {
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
        ManagedChannel channel = ManagedChannelBuilder.forAddress(host, port)
            .usePlaintext()
            .intercept(InternalAuth.client(token, timeoutMs))
            .idleTimeout(GrpcConstants.CHANNEL_IDLE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build();
        // On its own a channel waits up to two minutes between attempts to reconnect
        reconnect.scheduleWithFixedDelay(() -> {
            if (channel.getState(false) == ConnectivityState.TRANSIENT_FAILURE) {
                channel.resetConnectBackoff();
            }
        }, 1, 1, TimeUnit.SECONDS);
        return channel;
    }

    @PreDestroy
    void stopReconnecting() {
        reconnect.shutdownNow();
    }
}
