package com.tomato.live.dispatch.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.UUID;

@Component
public class DispatchPolicy {
    final boolean batching;
    final boolean surge;
    final double destinationRadiusMeters;
    final double surgeRadiusMeters;

    public DispatchPolicy(
            @Value("${app.dispatch.batching-enabled:false}") boolean batching,
            @Value("${app.dispatch.surge-enabled:false}") boolean surge,
            @Value("${app.dispatch.batch-destination-radius-meters:1000}")
                    double destinationRadiusMeters,
            @Value("${app.dispatch.surge-radius-meters:2000}") double surgeRadiusMeters) {
        if (!Double.isFinite(destinationRadiusMeters)
                || destinationRadiusMeters <= 0
                || !Double.isFinite(surgeRadiusMeters)
                || surgeRadiusMeters <= 0) {
            throw new IllegalArgumentException("Dispatch radii must be positive and finite");
        }
        this.batching = batching;
        this.surge = surge;
        this.destinationRadiusMeters = destinationRadiusMeters;
        this.surgeRadiusMeters = surgeRadiusMeters;
    }

    record Candidate(
            UUID rider,
            double distanceMeters,
            int capacity,
            int assigned,
            int pending,
            boolean compatible,
            int nearbyDemand,
            int nearbySupply) {}

    boolean eligible(Candidate c) {
        int limit = batching ? Math.min(2, c.capacity()) : c.capacity();
        return c.assigned() + c.pending() < limit
                && (!batching || (c.pending() == 0 && (c.assigned() == 0 || c.compatible())));
    }

    Comparator<Candidate> ranking() {
        return Comparator.<Candidate>comparingInt(c -> batching && c.assigned() == 1 ? 0 : 1)
                .thenComparingDouble(c -> c.distanceMeters() + surgePenalty(c))
                .thenComparing(Candidate::rider);
    }

    private double surgePenalty(Candidate c) {
        if (!surge) return 0;
        // Preserve scarce riders in busy zones when another suitable rider is nearby.
        double pressure = (double) c.nearbyDemand() / Math.max(1, c.nearbySupply());
        return Math.min(5000, Math.max(0, pressure - 1) * 500);
    }
}
