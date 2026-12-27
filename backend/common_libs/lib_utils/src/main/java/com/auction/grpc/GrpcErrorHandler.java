package com.auction.grpc;

import com.auction.exception.*;
import io.grpc.Status;
import io.grpc.StatusException;
import io.grpc.StatusRuntimeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Utility class for handling exceptions and mapping them to appropriate gRPC status codes.
 *
 * Provides methods to:
 * - Convert exceptions to gRPC StatusRuntimeException
 * - Map application exceptions to gRPC Status
 * - Handle error logging with context
 * - Create proper error responses with meaningful messages
 */
public class GrpcErrorHandler {
    private static final Logger log = LoggerFactory.getLogger(GrpcErrorHandler.class);

    /** What a caller learns about a failure that is our fault. The details are in the log. */
    public static final String INTERNAL_MESSAGE = "Internal server error";

    private GrpcErrorHandler() {
        // Utility class
    }

    /**
     * Converts an exception to a gRPC StatusRuntimeException.
     *
     * Handles both application exceptions and unexpected runtime exceptions.
     * Logs appropriate error levels based on severity.
     *
     * @param exception The exception to convert
     * @param context   Additional context for logging (method name, operation)
     * @return StatusRuntimeException with appropriate gRPC Status
     */
    public static StatusRuntimeException handleException(Throwable exception, String context) {
        // Every branch below extends GrpcException, so the specific types have to
        // be matched before the base type or their handlers are unreachable.
        if (exception instanceof ValidationException validationException) {
            return handleValidationException(validationException, context);
        } else if (exception instanceof AuthenticationException authenticationException) {
            return handleAuthenticationException(authenticationException, context);
        } else if (exception instanceof ResourceNotFoundException resourceNotFoundException) {
            return handleResourceNotFoundException(resourceNotFoundException, context);
        } else if (exception instanceof ServiceException serviceException) {
            return handleServiceException(serviceException, context);
        } else if (exception instanceof GrpcException grpcException) {
            return handleGrpcException(grpcException, context);
        } else if (exception instanceof IllegalArgumentException) {
            // How ServiceExceptionUtils reports a request that breaks a rule
            log.warn("Request refused in {}: {}", context, exception.getMessage());
            return Status.INVALID_ARGUMENT.withDescription(exception.getMessage()).asRuntimeException();
        } else if (exception instanceof IllegalStateException) {
            log.warn("Request refused in {}: {}", context, exception.getMessage());
            return Status.FAILED_PRECONDITION.withDescription(exception.getMessage()).asRuntimeException();
        } else {
            return handleUnexpectedException(exception, context);
        }
    }

    /**
     * Handles GrpcException - extracts status and details for logging.
     */
    private static StatusRuntimeException handleGrpcException(GrpcException exception, String context) {
        log.debug("gRPC exception in {}: {} [{}] - {}",
            context, exception.getErrorCode(), exception.getGrpcStatus(), exception.getMessage());

        Status status = exception.getGrpcStatus()
            .withDescription(exception.getMessage());

        if (exception.getDetails() != null) {
            status = status.withCause(new Throwable(exception.getDetails()));
        }

        return status.asRuntimeException();
    }

    /**
     * Handles ValidationException - indicates client error in request.
     */
    private static StatusRuntimeException handleValidationException(ValidationException exception, String context) {
        String field = exception.getFieldName();
        String message = field != null
            ? String.format("Validation failed for field '%s': %s", field, exception.getMessage())
            : "Validation failed: " + exception.getMessage();

        log.debug("Validation error in {}: {}", context, message);

        return exception.getGrpcStatus()
            .withDescription(message)
            .asRuntimeException();
    }

    /**
     * Handles AuthenticationException - indicates authentication/authorization failure.
     */
    private static StatusRuntimeException handleAuthenticationException(AuthenticationException exception, String context) {
        log.warn("Authentication failure in {}: {}", context, exception.getMessage());

        return exception.getGrpcStatus()
            .withDescription(exception.getMessage())
            .asRuntimeException();
    }

    /**
     * Handles ResourceNotFoundException - resource not found.
     */
    private static StatusRuntimeException handleResourceNotFoundException(ResourceNotFoundException exception, String context) {
        log.debug("Resource not found in {}: {}", context, exception.getMessage());

        return exception.getGrpcStatus()
            .withDescription(exception.getMessage())
            .asRuntimeException();
    }

    /**
     * Handles ServiceException - service operation failure.
     */
    private static StatusRuntimeException handleServiceException(ServiceException exception, String context) {
        if (exception.getErrorType() == ServiceException.ServiceErrorType.INTERNAL_ERROR) {
            log.error("Service error in {}: {}", context, exception.getMessage(), exception.getCause());
        } else {
            log.warn("Service error in {}: {} [{}]", context, exception.getMessage(), exception.getErrorType());
        }

        Status status = exception.getGrpcStatus()
            .withDescription(exception.getMessage());

        if (exception.getCause() != null) {
            status = status.withCause(exception.getCause());
        }

        return status.asRuntimeException();
    }

    /**
     * Handles unexpected exceptions - logs as error and returns INTERNAL status.
     */
    private static StatusRuntimeException handleUnexpectedException(Throwable exception, String context) {
        log.error("Unexpected error in {}: {}", context, exception.getMessage(), exception);

        return Status.INTERNAL
            .withDescription(INTERNAL_MESSAGE)
            .withCause(exception)
            .asRuntimeException();
    }

    /**
     * Creates a proper gRPC Status from a Status code and message.
     *
     * @param status  The gRPC status code
     * @param message The error message
     * @return StatusException ready to be thrown
     */
    public static StatusException toStatusException(Status status, String message) {
        return status.withDescription(message).asException();
    }

    /**
     * Converts HTTP status codes to gRPC Status codes.
     * Useful when calling HTTP services from gRPC services.
     *
     * @param httpStatus The HTTP status code
     * @param message    The error message
     * @return gRPC Status
     */
    public static Status httpStatusToGrpcStatus(int httpStatus, String message) {
        if (httpStatus >= 200 && httpStatus < 300) {
            return Status.OK;
        } else if (httpStatus == 400 || httpStatus == 422) {
            return Status.INVALID_ARGUMENT;
        } else if (httpStatus == 401) {
            return Status.UNAUTHENTICATED;
        } else if (httpStatus == 403) {
            return Status.PERMISSION_DENIED;
        } else if (httpStatus == 404) {
            return Status.NOT_FOUND;
        } else if (httpStatus == 408) {
            return Status.DEADLINE_EXCEEDED;
        } else if (httpStatus == 409) {
            return Status.FAILED_PRECONDITION;
        } else if (httpStatus == 429) {
            return Status.RESOURCE_EXHAUSTED;
        } else if (httpStatus >= 500) {
            return Status.INTERNAL;
        } else if (httpStatus == 503) {
            return Status.UNAVAILABLE;
        } else {
            return Status.UNKNOWN;
        }
    }

    /**
     * The message of an error we raised on purpose. Any other message, for example
     * of a failed query, could tell a caller about tables and hosts.
     */
    public static String publicMessage(Throwable exception) {
        return exception instanceof GrpcException || exception instanceof IllegalArgumentException
                || exception instanceof IllegalStateException
            ? exception.getMessage() : INTERNAL_MESSAGE;
    }
}
