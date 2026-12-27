package com.tomato.live.rider;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.live.rider.service.RiderLocationService;

import org.junit.jupiter.api.Test;

import java.time.Instant;

class RiderAvailabilityTest {
    @Test
    void offlineAtSixtySeconds() {
        var service = new RiderLocationService(null, null);
        var now = Instant.parse("2026-01-01T00:01:00Z");
        assertTrue(service.isOnline(now.minusSeconds(60).plusNanos(1), now));
        assertFalse(service.isOnline(now.minusSeconds(60), now));
        assertFalse(service.isOnline(now.minusSeconds(61), now));
        assertFalse(service.isOnline(null, now));
    }
}
