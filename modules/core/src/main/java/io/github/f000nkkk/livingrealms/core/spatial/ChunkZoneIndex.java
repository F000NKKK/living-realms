package io.github.f000nkkk.livingrealms.core.spatial;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

    private final Map<StoredKey, Bucket> buckets = new HashMap<>();
    private final ProbeKey probe = new ProbeKey();
    private final Map<NamespacedId, Bucket> largeZones = new HashMap<>();

    private static final class Bucket {
        private int head = SpatialMemberships.EMPTY;
    }

    private static final class Slot {
        private final int index;
        private int memberships = 1;

        Slot(int index) {
            this.index = index;
        }
    }

    private final Map<UUID, Slot> slots = new HashMap<>();
    private final SpatialQueryScratch scratch;
    private final SpatialMemberships memberships;
    private final UUID[] ids;

    private record Storage(SpatialQueryScratch scratch, SpatialMemberships memberships, int capacity) {}

    ChunkZoneIndex(int capacity) {
        this(allocateStorage(capacity, new MemoryBudget(SpatialZoneRegistry.indexMemoryBytes(capacity)))
                .unwrapOrElse(error -> { throw new IllegalArgumentException("Invalid trusted spatial index capacity"); }));
    }

    private ChunkZoneIndex(Storage storage) {
        scratch = storage.scratch();
        memberships = storage.memberships();
        ids = new UUID[storage.capacity()];
    }

    static Result<ChunkZoneIndex, ZoneMutationError> create(int capacity, MemoryBudget budget) {
        return allocateStorage(capacity, budget).map(ChunkZoneIndex::new);
    }

    private static Result<Storage, ZoneMutationError> allocateStorage(int capacity, MemoryBudget budget) {
        if (capacity <= 0 || capacity > SpatialMemberships.MAX_ZONE_CAPACITY) {
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err(ZoneMutationError.CAPACITY_EXCEEDED);
        }
        return SpatialQueryScratch.create(capacity, budget).andThen(scratch -> {
            boolean retained = false;
            try {
                var result = SpatialMemberships.create(capacity, budget)
                        .map(memberships -> new Storage(scratch, memberships, capacity));
                retained = result.isOk();
                return result;
            } finally {
                if (!retained) {
                    scratch.close();
                }
            }
        });
    }

    void add(SpatialZone zone) {
        var slot = slots.get(zone.id());
        if (slot == null) {
            slot = new Slot(scratch.acquire());
            slots.put(zone.id(), slot);
            ids[slot.index] = zone.id();
        } else {
            // The broad phase also supports a repeated ID in another dimension.
            slot.memberships++;
        }
        var definition = zone.definition();
        var span = ChunkSpan.of(definition.bounds());
        int index = slot.index;
        if (span.cells() > MAX_ZONE_CELLS) {
            addMembership(largeZones.computeIfAbsent(definition.dimension(), ignored -> new Bucket()), index);
        } else {
            span.forEach(key -> addBucket(definition.dimension(), key, index));
        }
    }

    void remove(SpatialZone zone) {
        var definition = zone.definition();
        var span = ChunkSpan.of(definition.bounds());
        var slot = slots.get(zone.id());
        int index = slot.index;
        if (span.cells() > MAX_ZONE_CELLS) {
            var bucket = largeZones.get(definition.dimension());
            if (removeMembership(bucket, index)) {
                largeZones.remove(definition.dimension());
            }
        } else {
            span.forEach(key -> removeBucket(definition.dimension(), key, index));
        }
        if (--slot.memberships == 0) {
            slots.remove(zone.id());
            ids[index] = null;
            scratch.release(index);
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

    private boolean anyMember(Bucket bucket, Predicate<UUID> predicate) {
        if (bucket != null) {
            for (int row = bucket.head; row != SpatialMemberships.EMPTY; row = memberships.next(row)) {
                if (predicate.test(ids[memberships.slot(row)])) {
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

    private void collect(Bucket bucket, List<UUID> ordered) {
        if (bucket != null) {
            for (int row = bucket.head; row != SpatialMemberships.EMPTY; row = memberships.next(row)) {
                int slot = memberships.slot(row);
                if (scratch.firstVisit(slot)) {
                    ordered.add(ids[slot]);
                }
            }
        }
    }

    @Override
    public void close() {
        try {
            memberships.close();
        } finally {
            scratch.close();
        }
        java.util.Arrays.fill(ids, null);
        slots.clear();
        buckets.clear();
        largeZones.clear();
    }

    private Bucket bucket(NamespacedId dimension, long coordinates) {
        probe.select(dimension, coordinates);
        return buckets.get(probe);
    }

    private void addBucket(NamespacedId dimension, long coordinates, int slot) {
        var bucket = bucket(dimension, coordinates);
        if (bucket == null) {
            bucket = new Bucket();
            buckets.put(new StoredKey(dimension, coordinates), bucket);
        }
        addMembership(bucket, slot);
    }

    private void removeBucket(NamespacedId dimension, long coordinates, int slot) {
        if (removeMembership(bucket(dimension, coordinates), slot)) {
            buckets.remove(probe);
        }
    }

    private void addMembership(Bucket bucket, int slot) {
        bucket.head = memberships.add(bucket.head, slot);
    }

    /** Called only for live index membership; empty buckets must not accumulate under churn. */
    private boolean removeMembership(Bucket bucket, int slot) {
        bucket.head = memberships.remove(bucket.head, slot);
        return bucket.head == SpatialMemberships.EMPTY;
    }

    int bucketCount() {
        return buckets.size();
    }

    int largeDimensionCount() {
        return largeZones.size();
    }
}
