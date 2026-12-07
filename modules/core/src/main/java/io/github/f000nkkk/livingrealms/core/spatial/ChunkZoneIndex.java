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
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Derived owner-local broad phase. The registry remains the source of truth. */
final class ChunkZoneIndex implements AutoCloseable {

    static final int MAX_ZONE_CELLS = 64;
    static final int MAX_QUERY_CELLS = 256;

    /** Stored keys are immutable; the separate probe is never inserted into the map. */
    sealed interface CellKey permits StoredKey, ProbeKey {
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

    record StoredKey(NamespacedId dimension, long coordinates) implements CellKey {
        @Override
        public int hashCode() { return cellHash(); }

        @Override
        public boolean equals(Object other) { return sameCell(other); }
    }

    static final class ProbeKey implements CellKey {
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

    private static final class Slot {
        private final int index;
        private int memberships = 1;

        Slot(int index) {
            this.index = index;
        }
    }

    private final Map<UUID, Slot> slots = new HashMap<>();
    private final SpatialQueryScratch scratch;

    ChunkZoneIndex(int capacity) {
        this(SpatialQueryScratch.create(capacity,
                new MemoryBudget(SpatialZoneRegistry.queryMemoryBytes(capacity)))
                .unwrapOrElse(error -> { throw new IllegalArgumentException("Invalid trusted spatial index capacity"); }));
    }

    private ChunkZoneIndex(SpatialQueryScratch scratch) {
        this.scratch = scratch;
    }

    static Result<ChunkZoneIndex, ZoneMutationError> create(int capacity, MemoryBudget budget) {
        return SpatialQueryScratch.create(capacity, budget).map(ChunkZoneIndex::new);
    }

    void add(SpatialZone zone) {
        var slot = slots.get(zone.id());
        if (slot == null) {
            slots.put(zone.id(), new Slot(scratch.acquire()));
        } else {
            // The broad phase also supports a repeated ID in another dimension.
            slot.memberships++;
        }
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
        var slot = slots.get(zone.id());
        if (--slot.memberships == 0) {
            slots.remove(zone.id());
            scratch.release(slot.index);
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
        scratch.begin();
        var ordered = new ArrayList<UUID>();
        collect(largeZones.get(dimension), ordered);
        span.forEach(key -> collect(bucket(dimension, key), ordered));
        ordered.sort(UUID::compareTo);
        return some(List.copyOf(ordered));
    }

    private void collect(Set<UUID> members, List<UUID> ordered) {
        if (members != null) {
            for (var id : members) {
                if (scratch.firstVisit(slots.get(id).index)) {
                    ordered.add(id);
                }
            }
        }
    }

    @Override
    public void close() {
        scratch.close();
        slots.clear();
        buckets.clear();
        largeZones.clear();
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
