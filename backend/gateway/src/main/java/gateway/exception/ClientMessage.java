package gateway.exception;

import com.auction.exception.GrpcException;
import com.auction.grpc.GrpcErrorHandler;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;

/** What the user is told when a request failed. */
public final class ClientMessage {
    static final String TRY_AGAIN = "Please try again later";

    private ClientMessage() {
    }

    /** The reason if the request was refused on purpose, otherwise nothing about our insides. */
    public static String of(Throwable error) {
        if (!isRefusal(error)) {
            return TRY_AGAIN;
        }
        Status status = grpcStatus(error);
        String message = status != null ? status.getDescription() : GrpcErrorHandler.publicMessage(error);
        return message != null ? message : TRY_AGAIN;
    }

    /** Whether the request itself was the problem. If not, the same request may work later. */
    public static boolean isRefusal(Throwable error) {
        Status status = grpcStatus(error);
        if (status == null) {
            return error instanceof GrpcException || error instanceof IllegalArgumentException
                || error instanceof IllegalStateException;
        }
        return switch (status.getCode()) {
            case INVALID_ARGUMENT, NOT_FOUND, ALREADY_EXISTS, FAILED_PRECONDITION, PERMISSION_DENIED,
                 UNAUTHENTICATED, RESOURCE_EXHAUSTED -> true;
            default -> false;
        };
    }

    /** Some clients wrap the answer of a service in an exception of their own. */
    private static Status grpcStatus(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof StatusRuntimeException grpc) {
                return grpc.getStatus();
            }
        }
        return null;
    }
}
