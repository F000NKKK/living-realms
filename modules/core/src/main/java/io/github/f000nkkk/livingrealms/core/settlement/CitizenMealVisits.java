package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Owner-thread confined bounded meal assignments, including stationary arrival holds. */
public final class CitizenMealVisits<T> {
    public static final int CAPACITY = 4;
    private record Entry<T>(NamespacedId dimension, BlockPoint berth, T job) {}
    private final LinkedHashMap<UUID, Entry<T>> entries = new LinkedHashMap<>();

    public boolean full() { return entries.size() >= CAPACITY; }
    public boolean busy(UUID citizen) { return entries.containsKey(citizen); }

    public boolean reserved(NamespacedId dimension, UUID citizen, BlockPoint berth) {
        for (var entry : entries.entrySet()) {
            var value = entry.getValue();
            if (!entry.getKey().equals(citizen) && value.dimension().equals(dimension)
                    && value.berth().equals(berth)) return true;
        }
        return false;
    }

    public boolean admit(UUID citizen, NamespacedId dimension, BlockPoint berth, T job) {
        requireNonNull(citizen);
        requireNonNull(dimension);
        requireNonNull(berth);
        requireNonNull(job);
        if (full() || busy(citizen) || reserved(dimension, citizen, berth)) return false;
        entries.put(citizen, new Entry<>(dimension, berth, job));
        return true;
    }

    public boolean remove(UUID citizen, T expected) {
        var entry = entries.get(citizen);
        if (entry == null || entry.job() != expected) return false;
        entries.remove(citizen);
        return true;
    }

    /** At most CAPACITY detached references; removing a completed job cannot disturb iteration. */
    public List<T> snapshot() {
        var result = new ArrayList<T>(entries.size());
        for (var entry : entries.values()) result.add(entry.job());
        return List.copyOf(result);
    }

    /** Releases every held job before propagating callback failures. */
    public void clear(Consumer<T> release) {
        requireNonNull(release);
        var snapshot = snapshot();
        entries.clear();
        RuntimeException failure = null;
        for (var job : snapshot) {
            try {
                release.accept(job);
            } catch (RuntimeException error) {
                if (failure == null) {
                    failure = error;
                } else if (failure != error) {
                    failure.addSuppressed(error);
                }
            }
        }
        if (failure != null) throw failure;
    }
}
