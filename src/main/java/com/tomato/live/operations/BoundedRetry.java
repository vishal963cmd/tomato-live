package com.tomato.live.operations;

import java.util.function.Predicate;
import java.util.function.Supplier;

/** One retry for operations whose repetition is known to be safe. */
public final class BoundedRetry {
    private BoundedRetry() {}

    public static <T> T once(Supplier<T> operation, Predicate<RuntimeException> transientFailure) {
        try {
            return operation.get();
        } catch (RuntimeException failure) {
            if (!transientFailure.test(failure)) throw failure;
            try {
                Thread.sleep(50);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw failure;
            }
            return operation.get();
        }
    }
}
