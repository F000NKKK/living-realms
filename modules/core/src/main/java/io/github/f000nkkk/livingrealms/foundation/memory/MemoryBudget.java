package io.github.f000nkkk.livingrealms.foundation.memory;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Hierarchical logical byte accounting. A tree shares one admission monitor. */
public final class MemoryBudget {

    private final long capacityBytes;
    private final MemoryBudget[] ancestors;
    private final Object monitor;
    private long reservedBytes;
    private long peakBytes;
    private long activeReservations;

    public MemoryBudget(long capacityBytes) {
        this(capacityBytes, new MemoryBudget[0], new Object());
    }

    private MemoryBudget(long capacityBytes, MemoryBudget[] ancestors, Object monitor) {
        if (capacityBytes < 0) {
            throw new IllegalArgumentException("Negative trusted memory budget");
        }
        this.capacityBytes = capacityBytes;
        this.ancestors = ancestors;
        this.monitor = monitor;
    }

    /** Child limits are additional ceilings, not reservations from the parent. */
    public MemoryBudget child(long capacityBytes) {
        var chain = java.util.Arrays.copyOf(ancestors, ancestors.length + 1);
        chain[ancestors.length] = this;
        return new MemoryBudget(capacityBytes, chain, monitor);
    }

    public long capacityBytes() {
        return capacityBytes;
    }

    public long reservedBytes() {
        synchronized (monitor) {
            return reservedBytes;
        }
    }

    /** Effective admission capacity, including every ancestor. */
    public long availableBytes() {
        synchronized (monitor) {
            return effectiveAvailable();
        }
    }

    public long peakBytes() {
        synchronized (monitor) {
            return peakBytes;
        }
    }

    /** Consistent logical accounting for this budget and its descendant reservations. */
    public MemoryBudgetSnapshot snapshot() {
        synchronized (monitor) {
            return new MemoryBudgetSnapshot(capacityBytes, reservedBytes, effectiveAvailable(),
                    peakBytes, activeReservations);
        }
    }

    public Result<MemoryReservation, MemoryError> reserve(long bytes) {
        synchronized (monitor) {
            if (bytes <= 0) {
                return err(new InvalidMemorySize(bytes));
            }
            long available = effectiveAvailable();
            if (bytes > available) {
                return err(new MemoryBudgetExceeded(bytes, available));
            }
            var reservation = new MemoryReservation(this, bytes);
            Result<MemoryReservation, MemoryError> outcome = ok(reservation);
            charge(bytes);
            for (var ancestor : ancestors) {
                ancestor.charge(bytes);
            }
            return outcome;
        }
    }

    private long effectiveAvailable() {
        long available = capacityBytes - reservedBytes;
        for (var ancestor : ancestors) {
            available = Math.min(available, ancestor.capacityBytes - ancestor.reservedBytes);
        }
        return available;
    }

    private void charge(long bytes) {
        reservedBytes += bytes;
        activeReservations++;
        peakBytes = Math.max(peakBytes, reservedBytes);
    }

    void release(long bytes) {
        synchronized (monitor) {
            reservedBytes -= bytes;
            activeReservations--;
            for (var ancestor : ancestors) {
                ancestor.reservedBytes -= bytes;
                ancestor.activeReservations--;
            }
        }
    }
}
