package gateway.grpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.auction.grpc.InternalAuth;
import com.auction.proto.auth.AuthServiceGrpc;
import com.auction.proto.auth.LogoutRequest;
import com.auction.proto.auth.LogoutResponse;
import com.auction.proto.auth.RegisterRequest;
import com.auction.proto.auth.RegisterResponse;

import io.grpc.ClientInterceptor;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.stub.StreamObserver;

class InternalAuthTest {
    private static final String TOKEN = "a-token-shared-by-all-our-services";

    private Server server;
    private ManagedChannel channel;

    @BeforeEach
    void start() throws Exception {
        server = NettyServerBuilder.forPort(0).intercept(InternalAuth.server(TOKEN))
            .addService(new AuthServiceGrpc.AuthServiceImplBase() {
                @Override
                public void logout(LogoutRequest request, StreamObserver<LogoutResponse> observer) {
                    observer.onNext(LogoutResponse.getDefaultInstance());
                    observer.onCompleted();
                }

                @Override
                public void register(RegisterRequest request, StreamObserver<RegisterResponse> observer) {
                    // Never answers
                }
            }).build().start();
        channel = NettyChannelBuilder.forAddress("localhost", server.getPort()).usePlaintext().build();
    }

    @AfterEach
    void stop() throws Exception {
        channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
    }

    private AuthServiceGrpc.AuthServiceBlockingStub client(ClientInterceptor... interceptors) {
        return AuthServiceGrpc.newBlockingStub(channel).withInterceptors(interceptors);
    }

    private static Status.Code failure(Runnable call) {
        return assertThrows(StatusRuntimeException.class, call::run).getStatus().getCode();
    }

    @Test
    void onlyCallersWithTheTokenGetThrough() {
        var request = LogoutRequest.getDefaultInstance();
        client(InternalAuth.client(TOKEN, 5_000)).logout(request);
        assertEquals(Status.Code.UNAUTHENTICATED, failure(() -> client().logout(request)));
        assertEquals(Status.Code.UNAUTHENTICATED,
            failure(() -> client(InternalAuth.client("some-other-token-of-the-right-length", 5_000)).logout(request)));
    }

    @Test
    void aSilentServiceDoesNotBlockTheCaller() {
        assertEquals(Status.Code.DEADLINE_EXCEEDED,
            failure(() -> client(InternalAuth.client(TOKEN, 200)).register(RegisterRequest.getDefaultInstance())));
    }

    @Test
    void aWeakTokenStopsTheServiceFromStarting() {
        assertThrows(IllegalArgumentException.class, () -> InternalAuth.server(""));
        assertThrows(IllegalArgumentException.class, () -> InternalAuth.client("short", 1));
    }
}
