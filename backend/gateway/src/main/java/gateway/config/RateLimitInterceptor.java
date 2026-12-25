package gateway.config;

import java.util.Map;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.net.InetAddresses;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Limits requests per minute. Logged-in users are counted by account, everybody
 * else by address. Guessing passwords or codes and placing bids have a stricter
 * limit of their own.
 */
@Component
public class RateLimitInterceptor implements HandlerInterceptor {
    private static final Logger log = LoggerFactory.getLogger(RateLimitInterceptor.class);

    private static final Pattern CREDENTIALS = Pattern.compile(
        "/api/auth/(login|register|google|verify-otp|reproduce-otp|forgot-password|reset-password|change-password)");
    private static final Pattern BIDDING = Pattern.compile("/api/bidder/products/[^/]+/(bids|buy-now)");
    /** Already authenticated by its signature, and Stripe calls from few addresses. */
    private static final String WEBHOOKS = "/api/webhooks/";

    private final RateLimiter limiter;
    private final ObjectMapper objectMapper;
    private final int credentialsLimit;
    private final int biddingLimit;
    private final int defaultLimit;

    public RateLimitInterceptor(RateLimiter limiter, ObjectMapper objectMapper,
                                @Value("${rate-limit.credentials-per-minute:20}") int credentialsLimit,
                                @Value("${rate-limit.bidding-per-minute:30}") int biddingLimit,
                                @Value("${rate-limit.default-per-minute:600}") int defaultLimit) {
        this.limiter = limiter;
        this.objectMapper = objectMapper;
        this.credentialsLimit = credentialsLimit;
        this.biddingLimit = biddingLimit;
        this.defaultLimit = defaultLimit;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String path = request.getRequestURI();
        if ("OPTIONS".equalsIgnoreCase(request.getMethod()) || path.startsWith(WEBHOOKS)) {
            return true;
        }

        String client = request.getUserPrincipal() != null
            ? "user:" + request.getUserPrincipal().getName() : "ip:" + clientIp(request);
        boolean post = "POST".equalsIgnoreCase(request.getMethod());
        RateLimiter.Result result;
        if (post && CREDENTIALS.matcher(path).matches()) {
            // Always by address: a logged-in account must not buy extra guesses
            result = limiter.count("credentials:ip:" + clientIp(request), credentialsLimit);
        } else if (post && BIDDING.matcher(path).matches()) {
            result = limiter.count("bidding:" + client, biddingLimit);
        } else {
            result = limiter.count("default:" + client, defaultLimit);
        }

        if (result.allowed()) {
            response.addHeader("X-Rate-Limit-Remaining", String.valueOf(result.remaining()));
            return true;
        }
        log.warn("Rate limit exceeded by {} on {}", client, path);
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType("application/json");
        response.addHeader("Retry-After", String.valueOf(result.retryAfterSeconds()));
        response.getWriter().write(objectMapper.writeValueAsString(Map.of(
            "success", false,
            "statusCode", HttpStatus.TOO_MANY_REQUESTS.value(),
            "message", "Too many requests. Please try again in " + result.retryAfterSeconds() + " seconds.")));
        return false;
    }

    /**
     * The address of the client. X-Forwarded-For is only believed when a proxy in
     * our own network sent it, and only its last entry: that proxy added it, while
     * the entries before it come from the client.
     */
    private static String clientIp(HttpServletRequest request) {
        String peer = request.getRemoteAddr();
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || !isInternal(peer)) {
            return peer;
        }
        String last = forwarded.substring(forwarded.lastIndexOf(',') + 1).trim();
        return InetAddresses.isInetAddress(last) ? last : peer;
    }

    private static boolean isInternal(String address) {
        if (!InetAddresses.isInetAddress(address)) {
            return false;
        }
        var parsed = InetAddresses.forString(address);
        return parsed.isLoopbackAddress() || parsed.isSiteLocalAddress();
    }
}
