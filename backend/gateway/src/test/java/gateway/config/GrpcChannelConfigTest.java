package gateway.config;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.auction.grpc.InternalAuth;
import com.auction.proto.auth.AuthServiceGrpc;
import com.auction.proto.auth.LogoutRequest;
import com.auction.proto.auth.LogoutResponse;

import io.grpc.ConnectivityState;
import io.grpc.Server;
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
}
