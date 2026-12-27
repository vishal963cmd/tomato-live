package com.tomato.live.tracking.service;

/** Bounds concurrent streams and prevents new admissions during shutdown. */
public final class StreamCapacity {
    private final int limit;
    private int active;
    private boolean stopping;

    public StreamCapacity(int limit) {
        if (limit < 1) throw new IllegalArgumentException("Stream limit must be positive");
        this.limit = limit;
    }

    public synchronized boolean acquire() {
        if (stopping || active >= limit) return false;
        active++;
        return true;
    }

    public synchronized void release() {
        if (active == 0) throw new IllegalStateException("No stream to release");
        active--;
    }

    public synchronized void stop() {
        stopping = true;
    }
}
