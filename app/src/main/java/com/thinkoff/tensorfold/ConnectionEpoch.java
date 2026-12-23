package com.thinkoff.tensorfold;

/** Serializes disconnect against late credential writes; contains no Android dependencies. */
final class ConnectionEpoch {
    private long generation;
    synchronized long current() { return generation; }
    synchronized boolean save(long expected, Runnable write) {
        if (generation != expected) return false;
        write.run();
        return true;
    }
    synchronized void end(Runnable clear) { generation++; clear.run(); }
}
