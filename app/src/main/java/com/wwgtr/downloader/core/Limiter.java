package com.wwgtr.downloader.core;

/** A speed limit shared by all connections; 0 means unlimited. */
public final class Limiter {
    private volatile long bytesPerSecond;
    private long next;

    public void set(long bytesPerSecond) {
        this.bytesPerSecond = bytesPerSecond;
    }

    public void take(int bytes) throws InterruptedException {
        long rate = bytesPerSecond;
        if (rate <= 0) return;
        long wait;
        synchronized (this) {
            long now = System.nanoTime();
            next = Math.max(next, now) + bytes * 1_000_000_000L / rate;
            wait = (next - now) / 1_000_000;
        }
        if (wait > 0) Thread.sleep(wait);
    }
}
