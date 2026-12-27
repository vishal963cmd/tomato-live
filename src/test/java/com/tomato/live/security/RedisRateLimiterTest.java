package com.tomato.live.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tomato.live.security.ratelimit.RedisRateLimiter;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;

class RedisRateLimiterTest {
    @Test
    void appliesCounterWindowAndDeniesRequestsAfterLimit() {
        ScriptCapturingTemplate redis = new ScriptCapturingTemplate();
        RedisRateLimiter limiter = new RedisRateLimiter(redis);

        assertTrue(limiter.allow("rate:login:client", 2, Duration.ofMinutes(1)));
        assertTrue(limiter.allow("rate:login:client", 2, Duration.ofMinutes(1)));
        assertFalse(limiter.allow("rate:login:client", 2, Duration.ofMinutes(1)));

        assertEquals(3, redis.executions);
        assertEquals(List.of("rate:login:client"), redis.lastKeys);
        assertEquals("60", redis.lastArguments[0]);
        assertEquals("2", redis.lastArguments[1]);
        assertTrue(redis.scriptSource.contains("redis.call('INCR'"));
        assertTrue(redis.scriptSource.contains("redis.call('TTL'"));
        assertTrue(redis.scriptSource.contains("redis.call('EXPIRE'"));
    }

    @Test
    void invalidWindowAndLimitAreRejectedBeforeRedisExecution() {
        ScriptCapturingTemplate redis = new ScriptCapturingTemplate();
        RedisRateLimiter limiter = new RedisRateLimiter(redis);

        assertThrows(
                IllegalArgumentException.class,
                () -> limiter.allow("key", 0, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> limiter.allow("key", 1, Duration.ZERO));
        assertThrows(
                IllegalArgumentException.class, () -> limiter.allow(" ", 1, Duration.ofSeconds(1)));
        assertEquals(0, redis.executions);
    }

    @Test
    void nullRedisResultFailsClosed() {
        ScriptCapturingTemplate redis = new ScriptCapturingTemplate();
        redis.returnNull = true;

        assertFalse(new RedisRateLimiter(redis).allow("key", 1, Duration.ofSeconds(1)));
    }

    private static final class ScriptCapturingTemplate extends StringRedisTemplate {
        private int executions;
        private long counter;
        private List<String> lastKeys;
        private Object[] lastArguments;
        private String scriptSource;
        private boolean returnNull;

        @Override
        @SuppressWarnings("unchecked")
        public <T> T execute(RedisScript<T> script, List<String> keys, Object... arguments) {
            executions++;
            lastKeys = List.copyOf(keys);
            lastArguments = arguments.clone();
            scriptSource = script.getScriptAsString();
            if (returnNull) return null;
            for (Object arg : arguments) {
                if (!(arg instanceof String)) {
                    throw new ClassCastException(
                            arg.getClass().getName() + " cannot be cast to java.lang.String");
                }
            }
            long limit = Long.parseLong((String) arguments[1]);
            return (T) Long.valueOf(++counter <= limit ? 1 : 0);
        }
    }
}
