package io.github.f000nkkk.livingrealms.core.ecs;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Identity within one owner-managed batch; not a globally unique job ID. */
public record ParallelTaskKey(long tick, NamespacedId system, int partition)
        implements Comparable<ParallelTaskKey> {

    public ParallelTaskKey {
        requireNonNull(system);
        if (tick < 0 || partition < 0) {
            throw new IllegalArgumentException("Negative task coordinate");
        }
    }

    @Override
    public int compareTo(ParallelTaskKey other) {
        int order = Long.compare(tick, other.tick);
        if (order != 0) {
            return order;
        }
        order = system.compareTo(other.system);
        return order == 0 ? Integer.compare(partition, other.partition) : order;
    }
}
