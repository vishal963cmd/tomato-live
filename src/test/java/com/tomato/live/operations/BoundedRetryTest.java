package com.tomato.live.operations;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

class BoundedRetryTest {
    @Test
    void retriesOnlyOnceForTransientFailures() {
        var attempts = new AtomicInteger();
        assertEquals(
                "ok",
                BoundedRetry.once(
                        () -> {
                            if (attempts.incrementAndGet() == 1)
                                throw new IllegalStateException("temporary");
                            return "ok";
                        },
                        e -> true));
        assertEquals(2, attempts.get());
    }

    @Test
    void propagatesPermanentAndRepeatedFailures() {
        var attempts = new AtomicInteger();
        assertThrows(
                IllegalStateException.class,
                () ->
                        BoundedRetry.once(
                                () -> {
                                    attempts.incrementAndGet();
                                    throw new IllegalStateException();
                                },
                                e -> false));
        assertEquals(1, attempts.get());
        attempts.set(0);
        assertThrows(
                IllegalStateException.class,
                () ->
                        BoundedRetry.once(
                                () -> {
                                    attempts.incrementAndGet();
                                    throw new IllegalStateException();
                                },
                                e -> true));
        assertEquals(2, attempts.get());
    }

    @Test
    void preservesInterruption() {
        try {
            Thread.currentThread().interrupt();
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            BoundedRetry.once(
                                    () -> {
                                        throw new IllegalStateException();
                                    },
                                    e -> true));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }
}
