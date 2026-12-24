package gateway.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.testcontainers.containers.GenericContainer;

import com.fasterxml.jackson.databind.ObjectMapper;

class RateLimiterTest {
    private static final Instant MINUTE = Instant.parse("2025-01-01T00:00:00Z");

    private static StringRedisTemplate redis(String host, int port) {
        var factory = new LettuceConnectionFactory(new RedisStandaloneConfiguration(host, port),
            LettuceClientConfiguration.builder().commandTimeout(Duration.ofSeconds(2)).build());
        factory.afterPropertiesSet();
        return new StringRedisTemplate(factory);
    }

    private static RateLimiter at(StringRedisTemplate redis, Instant time) {
        return new RateLimiter(redis, Clock.fixed(time, ZoneOffset.UTC));
    }

    @Test
    void gatewaysShareTheLimitUntilTheMinuteIsOver() {
        try (GenericContainer<?> container = new GenericContainer<>("redis:7.2-alpine").withExposedPorts(6379)) {
            container.start();
            var redis = redis(container.getHost(), container.getFirstMappedPort());
            var gateways = new RateLimiter[] {at(redis, MINUTE.plusSeconds(20)), at(redis, MINUTE.plusSeconds(20))};

            long allowed = IntStream.range(0, 40).parallel()
                .filter(i -> gateways[i % 2].count("ip:1.2.3.4", 10).allowed()).count();
            assertEquals(10, allowed);
            assertEquals(40, gateways[0].count("ip:1.2.3.4", 10).retryAfterSeconds());
            assertTrue(gateways[0].count("ip:5.6.7.8", 10).allowed());
            assertTrue(at(redis, MINUTE.plusSeconds(61)).count("ip:1.2.3.4", 10).allowed());
            assertTrue(redis.getExpire("ratelimit:ip:1.2.3.4:" + MINUTE.getEpochSecond() / 60) > 0);
        }
    }

    @Test
    void stillLimitsWithoutRedis() {
        RateLimiter limiter = at(redis("localhost", 1), MINUTE);
        assertEquals(10, IntStream.range(0, 25).filter(i -> limiter.count("ip:1.2.3.4", 10).allowed()).count());
    }

    @Test
    void passwordGuessesAreCountedByRealAddress() throws Exception {
        var interceptor = new RateLimitInterceptor(at(redis("localhost", 1), MINUTE), new ObjectMapper(), 2, 5, 100);
        assertTrue(login(interceptor, "10.0.0.1", "9.9.9.9, 1.2.3.4"));
        // The client can put anything in front of the address our proxy adds
        assertTrue(login(interceptor, "10.0.0.1", "8.8.8.8, 1.2.3.4"));
        assertFalse(login(interceptor, "10.0.0.1", "7.7.7.7, 1.2.3.4"));
        assertTrue(login(interceptor, "10.0.0.1", "4.3.2.1"));
        // Nobody outside our network can claim to be somebody else
        assertTrue(login(interceptor, "203.0.113.5", "1.1.1.1"));
        assertTrue(login(interceptor, "203.0.113.5", "2.2.2.2"));
        assertFalse(login(interceptor, "203.0.113.5", "3.3.3.3"));
    }

    private static boolean login(RateLimitInterceptor interceptor, String peer, String forwardedFor) throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.setRemoteAddr(peer);
        request.addHeader("X-Forwarded-For", forwardedFor);
        var response = new MockHttpServletResponse();
        boolean allowed = interceptor.preHandle(request, response, new Object());
        assertEquals(allowed ? 200 : 429, response.getStatus());
        return allowed;
    }
}
