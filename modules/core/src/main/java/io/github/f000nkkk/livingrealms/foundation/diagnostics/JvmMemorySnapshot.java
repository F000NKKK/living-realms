package io.github.f000nkkk.livingrealms.foundation.diagnostics;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.util.List;

/** Explicit JVM-wide observations, independent of LRMS logical reservations. */
public record JvmMemorySnapshot(MemoryUsage heap, MemoryUsage nonHeap, List<Collector> collectors) {

    public JvmMemorySnapshot {
        collectors = List.copyOf(collectors);
    }

    /** Negative counts/times are JVM-defined unsupported values, not zero. */
    public record Collector(String name, long collectionCount, long collectionTimeMillis) {}

    /** Non-atomic JVM-wide sample; call outside hot simulation loops. */
    public static JvmMemorySnapshot capture() {
        var memory = ManagementFactory.getMemoryMXBean();
        var collectors = ManagementFactory.getGarbageCollectorMXBeans().stream()
                .map(bean -> new Collector(bean.getName(), bean.getCollectionCount(), bean.getCollectionTime()))
                .toList();
        return new JvmMemorySnapshot(memory.getHeapMemoryUsage(), memory.getNonHeapMemoryUsage(), collectors);
    }
}
