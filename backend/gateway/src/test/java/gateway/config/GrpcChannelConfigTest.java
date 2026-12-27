package gateway.config;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.auction.grpc.InternalAuth;
import com.auction.proto.auth.AuthServiceGrpc;
import com.auction.proto.auth.LogoutRequest;
import com.auction.proto.auth.LogoutResponse;

import io.grpc.ConnectivityState;
import io.grpc.Server;
import io.grpc.StatusRuntimeException;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.stub.StreamObserver;

class GrpcChannelConfigTest {
    private static final String TOKEN = "a-token-shared-by-all-our-services";

    private static Server serve(int port) throws Exception {
        return NettyServerBuilder.forPort(port).intercept(InternalAuth.server(TOKEN))
            .addService(new AuthServiceGrpc.AuthServiceImplBase() {
                @Override
                public void logout(LogoutRequest request, StreamObserver<LogoutResponse> observer) {
                    observer.onNext(LogoutResponse.getDefaultInstance());
                    observer.onCompleted();
                }
            }).build().start();
    }

    @Test
    void aCallDuringARestartWaitsForTheService() throws Exception {
        Server server = serve(0);
        int port = server.getPort();
        var config = new GrpcChannelConfig(TOKEN, 10_000);
        var channel = config.userChannel("localhost", port);
        try {
            var client = AuthServiceGrpc.newFutureStub(channel);
            client.logout(LogoutRequest.getDefaultInstance()).get(5, TimeUnit.SECONDS);

            server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
            while (channel.getState(false) == ConnectivityState.READY) {
                Thread.sleep(10);
            }
            var duringRestart = client.logout(LogoutRequest.getDefaultInstance());
            Thread.sleep(2_500);
            server = serve(port);
            duringRestart.get(5, TimeUnit.SECONDS);
        } finally {
            config.stopReconnecting();
            channel.shutdownNow();
            server.shutdownNow();
        }
    }

    private static long millisUntilRefused(AuthServiceGrpc.AuthServiceBlockingStub client) {
        long start = System.nanoTime();
        assertThrows(StatusRuntimeException.class, () -> client.logout(LogoutRequest.getDefaultInstance()));
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    @Test
    void callsStopWaitingForAServiceThatStaysDown() throws Exception {
        Server server = serve(0);
        int port = server.getPort();
        server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        var config = new GrpcChannelConfig(TOKEN, 2_000);
        var channel = config.userChannel("localhost", port);
        try {
            var client = AuthServiceGrpc.newBlockingStub(channel);
            assertTrue(millisUntilRefused(client) >= 1_900, "the first calls wait");
            Thread.sleep(2_000);
            assertTrue(millisUntilRefused(client) < 1_000, "later ones do not");

            server = serve(port);
            Thread.sleep(2_500);
            client.logout(LogoutRequest.getDefaultInstance());
        } finally {
            config.stopReconnecting();
            channel.shutdownNow();
            server.shutdownNow();
        }
    }
}
