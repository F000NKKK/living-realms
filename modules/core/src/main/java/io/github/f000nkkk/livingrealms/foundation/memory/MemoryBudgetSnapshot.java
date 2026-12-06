package io.github.f000nkkk.livingrealms.foundation.memory;

/**
 * Atomic logical accounting snapshot. Reservations include descendants, not
 * JVM object overhead, process RSS or untracked native allocations.
 */
public record MemoryBudgetSnapshot(long capacityBytes, long reservedBytes,
        long availableBytes, long peakBytes, long activeReservations) {}
