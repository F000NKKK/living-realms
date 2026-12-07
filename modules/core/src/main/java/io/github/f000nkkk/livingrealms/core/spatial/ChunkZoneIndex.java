package io.github.f000nkkk.livingrealms.core.spatial;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Derived owner-local broad phase. The registry remains the source of truth. */
final class ChunkZoneIndex {

    static final int MAX_ZONE_CELLS = 64;
    static final int MAX_QUERY_CELLS = 256;

    /** Stored keys are immutable; the separate probe is never inserted into the map. */
    private sealed interface CellKey permits StoredKey, ProbeKey {
        NamespacedId dimension();
        long coordinates();

        default int cellHash() {
            return 31 * dimension().hashCode() + Long.hashCode(coordinates());
        }

        default boolean sameCell(Object other) {
            return other instanceof CellKey key && dimension().equals(key.dimension())
                    && coordinates() == key.coordinates();
        }
    }

    private record StoredKey(NamespacedId dimension, long coordinates) implements CellKey {
        @Override
        public int hashCode() { return cellHash(); }

        @Override
        public boolean equals(Object other) { return sameCell(other); }
    }

    private static final class ProbeKey implements CellKey {
        private NamespacedId dimension;
        private long coordinates;

        void select(NamespacedId dimension, long coordinates) {
            this.dimension = dimension;
            this.coordinates = coordinates;
        }

        @Override
        public NamespacedId dimension() { return dimension; }

        @Override
        public long coordinates() { return coordinates; }

        @Override
        public int hashCode() { return cellHash(); }

        @Override
        public boolean equals(Object other) { return sameCell(other); }
    }

    private final Map<StoredKey, Set<UUID>> buckets = new HashMap<>();
    private final ProbeKey probe = new ProbeKey();
    private final Map<NamespacedId, Set<UUID>> largeZones = new HashMap<>();

    void add(SpatialZone zone) {
        var definition = zone.definition();
        var span = ChunkSpan.of(definition.bounds());
        if (span.cells() > MAX_ZONE_CELLS) {
            addMembership(largeZones, definition.dimension(), zone.id());
        } else {
            span.forEach(key -> addBucket(definition.dimension(), key, zone.id()));
        }
    }

    void remove(SpatialZone zone) {
        var definition = zone.definition();
        var span = ChunkSpan.of(definition.bounds());
        if (span.cells() > MAX_ZONE_CELLS) {
            removeMembership(largeZones, definition.dimension(), zone.id());
        } else {
            span.forEach(key -> removeBucket(definition.dimension(), key, zone.id()));
        }
    }

    /** Membership depends only on dimension and horizontal chunk span, never on type or Y. */
    void update(SpatialZone previous, SpatialZone next) {
        var before = previous.definition();
        var after = next.definition();
        if (before.dimension().equals(after.dimension())) {
            var oldSpan = ChunkSpan.of(before.bounds());
            var newSpan = ChunkSpan.of(after.bounds());
            if (oldSpan.equals(newSpan)
                    || (oldSpan.cells() > MAX_ZONE_CELLS && newSpan.cells() > MAX_ZONE_CELLS)) {
                return;
            }
        }
        remove(previous);
        add(next);
    }

    /**
     * Existence-only broad phase: no ordered candidate set or result list.
     * Predicate must be side-effect free: a zone spanning multiple cells can be visited repeatedly.
     */
    boolean anyCandidate(NamespacedId dimension, Cuboid bounds, Predicate<UUID> predicate,
            BooleanSupplier scan) {
        var span = ChunkSpan.of(bounds);
        if (span.cells() > MAX_QUERY_CELLS) {
            return scan.getAsBoolean();
        }
        if (anyMember(largeZones.get(dimension), predicate)) {
            return true;
        }
        return span.anyMatch(key -> anyMember(bucket(dimension, key), predicate));
    }

    private static boolean anyMember(Set<UUID> members, Predicate<UUID> predicate) {
        if (members != null) {
            for (var id : members) {
                if (predicate.test(id)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** None requests a bounded registry scan; Some contains deduplicated ordered candidates. */
    Option<List<UUID>> candidates(NamespacedId dimension, Cuboid bounds) {
        var span = ChunkSpan.of(bounds);
        if (span.cells() > MAX_QUERY_CELLS) {
            return none();
        }
        var unique = new HashSet<>(largeZones.getOrDefault(dimension, Set.of()));
        span.forEach(key -> {
            var members = bucket(dimension, key);
            if (members != null) {
                unique.addAll(members);
            }
        });
        var ordered = new ArrayList<>(unique);
        ordered.sort(UUID::compareTo);
        return some(List.copyOf(ordered));
    }

    private Set<UUID> bucket(NamespacedId dimension, long coordinates) {
        probe.select(dimension, coordinates);
        return buckets.get(probe);
    }

    private void addBucket(NamespacedId dimension, long coordinates, UUID id) {
        var members = bucket(dimension, coordinates);
        if (members == null) {
            members = new HashSet<>();
            buckets.put(new StoredKey(dimension, coordinates), members);
        }
        members.add(id);
    }

    private void removeBucket(NamespacedId dimension, long coordinates, UUID id) {
        var members = bucket(dimension, coordinates);
        members.remove(id);
        if (members.isEmpty()) {
            buckets.remove(probe);
        }
    }

    private static <K> void addMembership(Map<K, Set<UUID>> entries, K key, UUID id) {
        entries.computeIfAbsent(key, ignored -> new HashSet<>()).add(id);
    }

    /** Called only for live index membership; empty buckets must not accumulate under churn. */
    private static <K> void removeMembership(Map<K, Set<UUID>> entries, K key, UUID id) {
        var members = entries.get(key);
        members.remove(id);
        if (members.isEmpty()) {
            entries.remove(key);
        }
    }

    int bucketCount() {
        return buckets.size();
    }

    int largeDimensionCount() {
        return largeZones.size();
    }
}
