package com.auction.grpc;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.TimeUnit;

import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ForwardingClientCall;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.ServerCall;
import io.grpc.ServerInterceptor;
import io.grpc.Status;

/**
 * Proof that a gRPC call comes from one of our services. The services trust the
 * user id in a request, so nobody else on the network may be able to call them.
 */
public final class InternalAuth {
    private static final Metadata.Key<String> TOKEN =
        Metadata.Key.of("x-internal-token", Metadata.ASCII_STRING_MARSHALLER);
    private static final int MIN_TOKEN_LENGTH = 32;
    /** Health checks come from the platform, which has no token, and reveal nothing. */
    private static final String HEALTH_SERVICE = "grpc.health.v1.Health";

    private InternalAuth() {
    }

    /**
     * Adds the token to every call, and a deadline to every call that has none.
     * A call waits for the connection until its deadline, so restarting a service
     * delays calls instead of failing them. A call that already reached the service
     * is not sent again.
     */
    public static ClientInterceptor client(String token, long timeoutMs) {
        String checked = requireStrong(token);
        return new ClientInterceptor() {
            @Override
            public <Q, R> ClientCall<Q, R> interceptCall(MethodDescriptor<Q, R> method, CallOptions options, Channel next) {
                CallOptions limited = (options.getDeadline() != null ? options
                    : options.withDeadlineAfter(timeoutMs, TimeUnit.MILLISECONDS)).withWaitForReady();
                return new ForwardingClientCall.SimpleForwardingClientCall<>(next.newCall(method, limited)) {
                    @Override
                    public void start(Listener<R> listener, Metadata headers) {
                        headers.put(TOKEN, checked);
                        super.start(listener, headers);
                    }
                };
            }
        };
    }

    /** Refuses every call without the token. */
    public static ServerInterceptor server(String token) {
        byte[] expected = requireStrong(token).getBytes(StandardCharsets.UTF_8);
        return new ServerInterceptor() {
            @Override
            public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers,
                                                               io.grpc.ServerCallHandler<Q, R> next) {
                String sent = headers.get(TOKEN);
                if (HEALTH_SERVICE.equals(call.getMethodDescriptor().getServiceName())
                        || sent != null && MessageDigest.isEqual(expected, sent.getBytes(StandardCharsets.UTF_8))) {
                    return next.startCall(call, headers);
                }
                call.close(Status.UNAUTHENTICATED.withDescription("Internal service only"), new Metadata());
                return new ServerCall.Listener<>() {
                };
            }
        };
    }

    private static String requireStrong(String token) {
        if (token == null || token.length() < MIN_TOKEN_LENGTH) {
            throw new IllegalArgumentException(
                "GRPC_INTERNAL_TOKEN must be at least " + MIN_TOKEN_LENGTH + " characters, the same in every service");
        }
        return token;
    }
}
