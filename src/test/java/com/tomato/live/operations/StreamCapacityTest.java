package com.tomato.live.operations;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.live.tracking.service.StreamCapacity;

import org.junit.jupiter.api.Test;

import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

class StreamCapacityTest {
    @Test
    void limitsConcurrentAdmissionsAndAllowsReuse() throws Exception {
        var capacity = new StreamCapacity(3);
        var admitted = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(12)) {
            var tasks =
                    java.util.stream.IntStream.range(0, 50)
                            .mapToObj(
                                    i ->
                                            pool.submit(
                                                    () -> {
                                                        if (capacity.acquire())
                                                            admitted.incrementAndGet();
                                                    }))
                            .toList();
            for (var task : tasks) task.get();
        }
        assertEquals(3, admitted.get());
        capacity.release();
        assertTrue(capacity.acquire());
        capacity.stop();
        capacity.release();
        assertFalse(capacity.acquire());
    }

    @Test
    void rejectsInvalidLimitsAndUnbalancedRelease() {
        assertThrows(IllegalArgumentException.class, () -> new StreamCapacity(0));
        assertThrows(IllegalStateException.class, () -> new StreamCapacity(1).release());
    }
}
