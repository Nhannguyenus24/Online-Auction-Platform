package gateway.config;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

/**
 * Counts requests per client and minute in Redis, so the limit holds however many
 * gateways run. Without Redis each gateway counts for itself: a looser limit is
 * better than none, and better than refusing everybody.
 */
@Component
public class RateLimiter {
    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);
    private static final Duration WINDOW = Duration.ofMinutes(1);
    /** After a Redis failure, do not make every request wait for the next one. */
    private static final Duration REDIS_PAUSE = Duration.ofSeconds(10);

    private static final RedisScript<Long> COUNT = RedisScript.of("""
        local count = redis.call('INCR', KEYS[1])
        if count == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end
        return count
        """, Long.class);

    private final StringRedisTemplate redis;
    private final Clock clock;
    private final Cache<String, AtomicLong> localCounts = Caffeine.newBuilder()
        .maximumSize(100_000).expireAfterWrite(WINDOW).build();
    private volatile long redisPausedUntil;

    @Autowired
    public RateLimiter(StringRedisTemplate redis) {
        this(redis, Clock.systemUTC());
    }

    RateLimiter(StringRedisTemplate redis, Clock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    /** @param remaining requests left in this minute, negative if this one is over the limit */
    public record Result(long remaining, long retryAfterSeconds) {
        public boolean allowed() {
            return remaining >= 0;
        }
    }

    public Result count(String client, int limitPerMinute) {
        long now = clock.millis();
        long window = now / WINDOW.toMillis();
        long secondsLeft = ((window + 1) * WINDOW.toMillis() - now + 999) / 1000;
        return new Result(limitPerMinute - increment("ratelimit:" + client + ":" + window, now), secondsLeft);
    }

    private long increment(String key, long now) {
        if (now >= redisPausedUntil) {
            try {
                Long count = redis.execute(COUNT, List.of(key), String.valueOf(WINDOW.toMillis()));
                if (count != null) {
                    return count;
                }
            } catch (DataAccessException e) {
                redisPausedUntil = now + REDIS_PAUSE.toMillis();
                log.error("Redis is not available, counting requests on this gateway only: {}", e.getMessage());
            }
        }
        return localCounts.get(key, k -> new AtomicLong()).incrementAndGet();
    }
}
