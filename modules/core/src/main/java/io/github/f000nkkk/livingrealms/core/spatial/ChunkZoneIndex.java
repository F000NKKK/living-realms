package io.github.f000nkkk.livingrealms.core.spatial;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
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

    private record ChunkKey(NamespacedId dimension, long coordinates) {}

    private final Map<ChunkKey, Set<UUID>> buckets = new HashMap<>();
    private final Map<NamespacedId, Set<UUID>> largeZones = new HashMap<>();

    void add(SpatialZone zone) {
        var definition = zone.definition();
        var span = ChunkSpan.of(definition.bounds());
        if (span.cells() > MAX_ZONE_CELLS) {
            addMembership(largeZones, definition.dimension(), zone.id());
        } else {
            span.forEach(key -> addMembership(buckets, new ChunkKey(definition.dimension(), key), zone.id()));
        }
    }

    void remove(SpatialZone zone) {
        var definition = zone.definition();
        var span = ChunkSpan.of(definition.bounds());
        if (span.cells() > MAX_ZONE_CELLS) {
            removeMembership(largeZones, definition.dimension(), zone.id());
        } else {
            span.forEach(key -> removeMembership(buckets, new ChunkKey(definition.dimension(), key), zone.id()));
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
        return span.anyMatch(key -> anyMember(buckets.get(new ChunkKey(dimension, key)), predicate));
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
        var result = new TreeSet<>(largeZones.getOrDefault(dimension, Set.of()));
        span.forEach(key -> result.addAll(buckets.getOrDefault(new ChunkKey(dimension, key), Set.of())));
        return some(List.copyOf(result));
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
