package com.tomato.live.dispatch.service;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.UUID;

class DispatchPolicyTest {
    private final UUID rider = UUID.randomUUID();

    @Test
    void batchingLimitsReservationsAndRequiresCompatibleRoute() {
        var policy = new DispatchPolicy(true, false, 1000, 2000);
        assertTrue(policy.eligible(new DispatchPolicy.Candidate(rider, 10, 3, 1, 0, true, 0, 0)));
        assertFalse(policy.eligible(new DispatchPolicy.Candidate(rider, 10, 3, 1, 0, false, 0, 0)));
        assertFalse(policy.eligible(new DispatchPolicy.Candidate(rider, 10, 3, 2, 0, true, 0, 0)));
        assertFalse(policy.eligible(new DispatchPolicy.Candidate(rider, 10, 1, 1, 0, true, 0, 0)));
        assertFalse(policy.eligible(new DispatchPolicy.Candidate(rider, 10, 2, 0, 1, true, 0, 0)));
    }

    @Test
    void surgePreservesScarceRidersAndCanBeDisabled() {
        var busy = new DispatchPolicy.Candidate(UUID.randomUUID(), 100, 2, 0, 0, true, 10, 1);
        var quiet = new DispatchPolicy.Candidate(UUID.randomUUID(), 500, 2, 0, 0, true, 1, 2);
        assertTrue(new DispatchPolicy(false, true, 1000, 2000).ranking().compare(quiet, busy) < 0);
        assertTrue(new DispatchPolicy(false, false, 1000, 2000).ranking().compare(busy, quiet) < 0);
    }

    @Test
    void batchingPrefersCompatibleAssignedRider() {
        var policy = new DispatchPolicy(true, false, 1000, 2000);
        var assigned = new DispatchPolicy.Candidate(UUID.randomUUID(), 800, 2, 1, 0, true, 0, 0);
        var empty = new DispatchPolicy.Candidate(UUID.randomUUID(), 100, 2, 0, 0, true, 0, 0);
        assertTrue(policy.ranking().compare(assigned, empty) < 0);
    }

    @Test
    void rejectsInvalidRadii() {
        assertThrows(
                IllegalArgumentException.class, () -> new DispatchPolicy(true, false, 0, 2000));
        assertThrows(
                IllegalArgumentException.class,
                () -> new DispatchPolicy(false, true, 1000, Double.NaN));
    }
}
