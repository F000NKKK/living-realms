package io.github.f000nkkk.livingrealms.foundation.memory;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Thread-safe logical byte accounting. No allocator or external callback runs under its monitor. */
public final class MemoryBudget {

    private final long capacityBytes;
    private long reservedBytes;
    private long peakBytes;

    public MemoryBudget(long capacityBytes) {
        if (capacityBytes < 0) {
            throw new IllegalArgumentException("Negative trusted memory budget");
        }
        this.capacityBytes = capacityBytes;
    }

    public long capacityBytes() {
        return capacityBytes;
    }

    public synchronized long reservedBytes() {
        return reservedBytes;
    }

    public synchronized long availableBytes() {
        return capacityBytes - reservedBytes;
    }

    public synchronized long peakBytes() {
        return peakBytes;
    }

    public synchronized Result<MemoryReservation, MemoryError> reserve(long bytes) {
        if (bytes <= 0) {
            return err(new InvalidMemorySize(bytes));
        }
        long available = capacityBytes - reservedBytes;
        if (bytes > available) {
            return err(new MemoryBudgetExceeded(bytes, available));
        }
        var reservation = new MemoryReservation(this, bytes);
        Result<MemoryReservation, MemoryError> outcome = ok(reservation);
        reservedBytes += bytes;
        peakBytes = Math.max(peakBytes, reservedBytes);
        return outcome;
    }

    synchronized void release(long bytes) {
        reservedBytes -= bytes;
    }
}
