package io.github.f000nkkk.livingrealms.foundation.memory;

/**
 * JVM-wide admission for LRMS-accounted Living Realms consumers. The ceiling
 * does not allocate memory or cover unaccounted Java/native/graphics usage.
 */
public final class ProcessMemoryBudget {
    private static final long GIB = 1024L * 1024 * 1024;
    private static final long SMALL_HEAP_THRESHOLD = 4 * GIB;
    private static final long MAX_ALLOWANCE = 3 * GIB;
    private static final MemoryBudget ROOT = new MemoryBudget(allowance(Runtime.getRuntime().maxMemory()));

    private ProcessMemoryBudget() {}

    /** Local ceilings remain in force; constructing one does not reserve anything. */
    public static MemoryBudget child(long localCapacityBytes) {
        return ROOT.child(localCapacityBytes);
    }

    /** Logical LRMS accounting, not an operating-system memory measurement. */
    public static MemoryBudgetSnapshot snapshot() {
        return ROOT.snapshot();
    }

    /** Leave at least three quarters of smaller heaps and at least 1 GiB plus half of larger heaps. */
    static long allowance(long heapMaxBytes) {
        if (heapMaxBytes < 0) throw new IllegalArgumentException("Negative JVM heap size");
        return heapMaxBytes < SMALL_HEAP_THRESHOLD ? heapMaxBytes / 4
                : Math.min(MAX_ALLOWANCE, heapMaxBytes / 2 - GIB);
    }
}
