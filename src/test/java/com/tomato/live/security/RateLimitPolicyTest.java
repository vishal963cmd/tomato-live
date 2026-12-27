package com.tomato.live.security;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.live.security.ratelimit.RedisRateLimiter;

import org.junit.jupiter.api.Test;

class RateLimitPolicyTest {
    @Test
    void protectsSensitiveRoutesAndLeavesRiderPingsUnthrottled() {
        assertEquals(10, RedisRateLimiter.policy("/api/auth/login").limit());
        assertEquals(1200, RedisRateLimiter.policy("/api/payments/webhook").limit());
        assertEquals(1200, RedisRateLimiter.policy("/api/payments/phonepe/callback").limit());
        assertNull(RedisRateLimiter.policy("/api/riders/id/location"));
    }
}
