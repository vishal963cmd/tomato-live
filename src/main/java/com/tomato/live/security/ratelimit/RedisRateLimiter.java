package com.tomato.live.security.ratelimit;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

@Service
public class RedisRateLimiter {
    private static final DefaultRedisScript<Long> INCREMENT_AND_CHECK =
            new DefaultRedisScript<>(
                    """
                    local count = redis.call('INCR', KEYS[1])
                    local ttl = redis.call('TTL', KEYS[1])
                    if count == 1 or ttl < 0 then
                      redis.call('EXPIRE', KEYS[1], ARGV[1])
                    end
                    if count <= tonumber(ARGV[2]) then
                      return 1
                    end
                    return 0
                    """,
                    Long.class);

    private final StringRedisTemplate redis;

    public RedisRateLimiter(StringRedisTemplate redis) {
        this.redis = Objects.requireNonNull(redis, "redis");
    }

    /**
     * Atomically increments a window counter and sets its expiry on the first request. A null
     * script result fails closed; Redis connection failures are left to the filter, which turns
     * them into a generic 503 response.
     */
    public boolean allow(String key, int limit, Duration window) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Rate-limit key is required");
        }
        if (limit < 1) {
            throw new IllegalArgumentException("Rate limit must be positive");
        }
        if (window == null || window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("Rate-limit window must be positive");
        }

        long seconds = Math.max(1, window.toSeconds());
        Long allowed =
                redis.execute(
                        INCREMENT_AND_CHECK,
                        List.of(key),
                        String.valueOf(seconds),
                        String.valueOf(limit));
        return Long.valueOf(1).equals(allowed);
    }

    public static Policy policy(String path) {
        if ("/api/auth/login".equals(path)) return new Policy(10, Duration.ofMinutes(1));
        if ("/api/payments/webhook".equals(path) || "/api/payments/phonepe/callback".equals(path))
            return new Policy(1200, Duration.ofMinutes(1));
        if ("/api/support/ask".equals(path)) return new Policy(20, Duration.ofMinutes(1));
        return null;
    }

    public record Policy(int limit, Duration window) {
        public Policy {
            if (limit < 1 || window == null || window.isZero() || window.isNegative()) {
                throw new IllegalArgumentException("Rate-limit policy must be positive");
            }
        }
    }
}
