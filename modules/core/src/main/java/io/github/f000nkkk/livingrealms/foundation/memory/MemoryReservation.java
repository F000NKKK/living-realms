package io.github.f000nkkk.livingrealms.foundation.memory;

/** Single accounting token. Closing is thread-safe and idempotent; it does not free physical memory. */
public final class MemoryReservation implements AutoCloseable {

    private final MemoryBudget budget;
    private final long bytes;
    private boolean closed;

    MemoryReservation(MemoryBudget budget, long bytes) {
        this.budget = budget;
        this.bytes = bytes;
    }

    public long bytes() {
        return bytes;
    }

    public synchronized boolean isClosed() {
        return closed;
    }

    @Override
    public synchronized void close() {
        if (!closed) {
            budget.release(bytes);
            closed = true;
        }
    }
}
