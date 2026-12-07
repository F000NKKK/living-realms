package io.github.f000nkkk.livingrealms.core.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ChunkZoneIndexTest {

    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId OTHER = new NamespacedId("test", "other");
    private static final NamespacedId TYPE = new NamespacedId("test", "type");
    private static final UUID OWNER = new UUID(0, 100);
    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final UUID THIRD = new UUID(0, 3);
    private static final UUID FOURTH = new UUID(0, 4);
    private static final int LIMIT = 80;
    private static final int ROUNDS = 2_000;
    private static final long SEED = 20261207L;

    private static Cuboid box(int x, int y, int z, int endX, int endY, int endZ) {
        return new Cuboid(new BlockPoint(x, y, z), new BlockPoint(endX, endY, endZ));
    }

    private static ZoneDefinition def(NamespacedId dimension, Cuboid bounds) {
        return new ZoneDefinition(dimension, TYPE, bounds);
    }

    private static SpatialZone zone(UUID id, NamespacedId dimension, Cuboid bounds) {
        return new SpatialZone(id, OWNER, def(dimension, bounds), Revision.INITIAL,
                Revision.INITIAL, Revision.INITIAL);
    }

    private static List<UUID> candidates(ChunkZoneIndex index, NamespacedId dimension, Cuboid bounds) {
        var seen = new java.util.TreeSet<UUID>();
        assertFalse(index.anyCandidate(dimension, bounds, id -> {
            assertTrue(seen.add(id.id()), "Duplicate broad-phase candidate");
            return false;
        }, () -> { throw new AssertionError("Unexpected fallback"); }));
        return List.copyOf(seen);
    }

    @Test
    void negativeCoordinatesAndExtremeSpanHaveExactChunkMath() {
        var span = ChunkSpan.of(box(-17, 0, -16, 0, 0, 0));
        assertEquals(new ChunkSpan(-2, 0, -1, 0), span);
        assertEquals(6, span.cells());
        var keys = new ArrayList<Long>();
        span.forEach(keys::add);
        assertEquals(List.of(0xfffffffeffffffffL, 0xfffffffe00000000L,
                0xffffffffffffffffL, 0xffffffff00000000L, 0x00000000ffffffffL, 0L), keys);
        for (int i = 0; i < keys.size(); i++) {
            assertEquals(i, span.ordinal(keys.get(i)));
        }
        var extreme = ChunkSpan.of(box(Integer.MIN_VALUE, 0, Integer.MIN_VALUE,
                Integer.MAX_VALUE, 0, Integer.MAX_VALUE));
        assertEquals(1L << 56, extreme.cells());
        try (var index = new ChunkZoneIndex(LIMIT)) {
            assertTrue(index.anyCandidate(WORLD, box(Integer.MIN_VALUE, 0, Integer.MIN_VALUE,
                    Integer.MAX_VALUE, 0, Integer.MAX_VALUE), id -> { throw new AssertionError(); }, () -> true));
        }
    }

    @Test
    void bucketsDeduplicateAndRetireEmptyMembershipAtBothLimits() {
        var index = new ChunkZoneIndex(LIMIT);
        var exact = box(0, 0, 0, ChunkZoneIndex.MAX_ZONE_CELLS * 16 - 1, 0, 0);
        var wide = box(0, 0, 0, ChunkZoneIndex.MAX_ZONE_CELLS * 16, 0, 0);
        var a = zone(FIRST, WORLD, exact);
        var b = zone(SECOND, WORLD, exact);
        var c = zone(THIRD, OTHER, wide);
        var d = zone(FOURTH, OTHER, wide);
        index.add(b);
        index.add(a);
        index.add(c);
        index.add(d);
        assertEquals(ChunkZoneIndex.MAX_ZONE_CELLS, index.bucketCount());
        assertEquals(1, index.largeDimensionCount());
        assertEquals(List.of(FIRST, SECOND), candidates(index, WORLD, exact));
        assertEquals(List.of(THIRD, FOURTH), candidates(index, OTHER, box(-1, 0, -1, -1, 0, -1)));
        assertEquals(List.of(), candidates(index, WORLD, box(-1, 0, -1, -1, 0, -1)));
        var queryLimit = box(0, 0, 0, ChunkZoneIndex.MAX_QUERY_CELLS * 16 - 1, 0, 0);
        assertEquals(List.of(FIRST, SECOND), candidates(index, WORLD, queryLimit));
        assertTrue(index.anyCandidate(WORLD, box(0, 0, 0, ChunkZoneIndex.MAX_QUERY_CELLS * 16, 0, 0),
                id -> { throw new AssertionError(); }, () -> true));
        index.remove(a);
        index.remove(c);
        assertEquals(ChunkZoneIndex.MAX_ZONE_CELLS, index.bucketCount());
        assertEquals(1, index.largeDimensionCount());
        assertEquals(List.of(SECOND), candidates(index, WORLD, exact));
        assertEquals(List.of(FOURTH), candidates(index, OTHER, exact));
        index.remove(b);
        index.remove(d);
        assertEquals(0, index.bucketCount());
        assertEquals(0, index.largeDimensionCount());
        assertEquals(List.of(), candidates(index, WORLD, exact));
        assertEquals(List.of(), candidates(index, OTHER, exact));
    }

    @Test
    void cellKeyEqualityIsSymmetricAndChecksEveryField() {
        var stored = new ChunkZoneIndex.StoredKey(WORLD, 0);
        var probe = new ChunkZoneIndex.ProbeKey();
        probe.select(WORLD, 0);
        assertEquals(stored, probe);
        assertEquals(probe, stored);
        assertEquals(stored.hashCode(), probe.hashCode());
        assertFalse(stored.equals(null));
        assertFalse(probe.equals("cell"));
        probe.select(OTHER, 0);
        assertFalse(stored.equals(probe));
        probe.select(WORLD, 1);
        assertFalse(probe.equals(stored));
    }

    @Test
    void fullMembershipArenaReusesRowsAcrossChunkAndLargeZoneTransitions() {
        var bounds = box(0, 0, 0, ChunkZoneIndex.MAX_ZONE_CELLS * 16 - 1, 0, 0);
        var moved = box(-1024, 0, 0, -1, 0, 0);
        var wide = box(0, 0, 0, 2047, 0, 0);
        try (var index = new ChunkZoneIndex(2)) {
            var a = zone(FIRST, WORLD, bounds);
            var b = zone(SECOND, WORLD, bounds);
            index.add(a);
            index.add(b);
            assertEquals(List.of(FIRST, SECOND), candidates(index, WORLD, bounds));
            for (int round = 0; round < 100; round++) {
                var relocated = zone(FIRST, WORLD, moved);
                index.update(a, relocated);
                assertEquals(List.of(SECOND), candidates(index, WORLD, bounds));
                assertEquals(List.of(FIRST), candidates(index, WORLD, moved));
                var large = zone(FIRST, OTHER, wide);
                index.update(relocated, large);
                assertEquals(List.of(FIRST), candidates(index, OTHER, bounds));
                index.update(large, a);
                assertEquals(List.of(FIRST, SECOND), candidates(index, WORLD, bounds));
            }
            index.remove(a);
            index.remove(b);
            assertEquals(0, index.bucketCount());
            assertEquals(0, index.largeDimensionCount());
        }
    }

    @Test
    void denseBucketUnlinksOldestMiddleAndNewestWithoutCorruptingOtherCells() {
        int count = 1024;
        var bounds = box(-16, 0, -16, 15, 0, 15);
        var moved = box(32, 0, 32, 47, 0, 47);
        try (var index = new ChunkZoneIndex(count)) {
            var zones = new ArrayList<SpatialZone>(count);
            var expected = new java.util.TreeSet<UUID>();
            for (int i = 0; i < count; i++) {
                var zone = zone(new UUID(0, i), WORLD, bounds);
                zones.add(zone);
                expected.add(zone.id());
                index.add(zone);
            }
            for (int position : new int[]{0, count / 2, count - 1}) {
                var original = zones.get(position);
                var relocated = zone(original.id(), WORLD, moved);
                index.update(original, relocated);
                expected.remove(original.id());
                assertEquals(List.copyOf(expected), candidates(index, WORLD, bounds));
                assertEquals(List.of(original.id()), candidates(index, WORLD, moved));
                index.update(relocated, original);
                expected.add(original.id());
                assertEquals(List.copyOf(expected), candidates(index, WORLD, bounds));
            }
            for (var zone : zones) {
                index.remove(zone);
            }
            assertEquals(0, index.bucketCount());
            assertEquals(List.of(), candidates(index, WORLD, bounds));
        }
    }

    @Test
    void slotReuseAtCapacityNeverSuppressesNewCandidates() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new ChunkZoneIndex(SpatialQueryScratch.MAX_CAPACITY + 1));
        try (var index = new ChunkZoneIndex(1)) {
            var bounds = box(0, 0, 0, 31, 0, 31);
            var first = zone(FIRST, WORLD, bounds);
            var second = zone(SECOND, WORLD, bounds);
            for (int i = 0; i < 1000; i++) {
                index.add(first);
                assertEquals(List.of(FIRST), candidates(index, WORLD, bounds));
                index.remove(first);
                index.add(second);
                assertEquals(List.of(SECOND), candidates(index, WORLD, bounds));
                index.remove(second);
                assertEquals(List.of(), candidates(index, WORLD, bounds));
            }
        }
    }

    @Test
    void mixedChunkHashesDistributeGridAndDiagonalCoordinates() {
        var hashes = new java.util.HashSet<Integer>();
        var diagonal = new java.util.HashSet<Integer>();
        var probe = new ChunkZoneIndex.ProbeKey();
        for (int x = -16; x < 16; x++) {
            for (int z = -16; z < 16; z++) {
                long packed = ((long) x << Integer.SIZE) | Integer.toUnsignedLong(z);
                var stored = new ChunkZoneIndex.StoredKey(WORLD, packed);
                probe.select(WORLD, packed);
                assertEquals(stored.hashCode(), probe.hashCode());
                hashes.add(stored.hashCode());
                if (x == z) {
                    diagonal.add(stored.hashCode());
                }
            }
        }
        // Fixed regression fixture: raw XOR folding gives only 32 grid hashes and one diagonal hash.
        assertEquals(1024, hashes.size());
        assertEquals(32, diagonal.size());
    }

    @Test
    void reusableProbeSeparatesCollidingChunkKeysAndDimensions() {
        var index = new ChunkZoneIndex(LIMIT);
        // Distinct packed keys with equal low 32 bits after the Foundation mixer.
        var origin = box(171 * 16, 0, 110 * 16, 171 * 16 + 15, 0, 110 * 16 + 15);
        var diagonal = box(194 * 16, 0, 351 * 16, 194 * 16 + 15, 0, 351 * 16 + 15);
        long firstKey = ((long) 171 << Integer.SIZE) | 110;
        long secondKey = ((long) 194 << Integer.SIZE) | 351;
        assertEquals(new ChunkZoneIndex.StoredKey(WORLD, firstKey).hashCode(),
                new ChunkZoneIndex.StoredKey(WORLD, secondKey).hashCode());
        var a = zone(FIRST, WORLD, origin);
        var b = zone(SECOND, WORLD, diagonal);
        var c = zone(THIRD, OTHER, diagonal);
        index.add(a);
        index.add(b);
        index.add(c);
        for (int query = 0; query < 1000; query++) {
            assertEquals(List.of(FIRST), candidates(index, WORLD, origin));
            assertEquals(List.of(SECOND), candidates(index, WORLD, diagonal));
            assertEquals(List.of(THIRD), candidates(index, OTHER, diagonal));
            assertEquals(List.of(), candidates(index, OTHER, origin));
        }
        index.remove(a);
        assertEquals(2, index.bucketCount());
        assertEquals(List.of(SECOND), candidates(index, WORLD, diagonal));
        assertEquals(List.of(THIRD), candidates(index, OTHER, diagonal));
        index.remove(b);
        index.remove(c);
        assertEquals(0, index.bucketCount());
    }

    @Test
    void signedCandidateIdsAndDeduplicationSurviveSubsequentQueries() {
        var index = new ChunkZoneIndex(LIMIT);
        var wide = box(-16, 0, -16, 31, 0, 31);
        var low = new UUID(Long.MIN_VALUE, Long.MAX_VALUE);
        var high = new UUID(Long.MAX_VALUE, Long.MIN_VALUE);
        var a = zone(high, WORLD, wide);
        var b = zone(FIRST, WORLD, wide);
        var c = zone(low, WORLD, wide);
        index.add(a);
        index.add(b);
        index.add(c);
        var published = candidates(index, WORLD, wide);
        assertEquals(List.of(low, FIRST, high), published);
        index.remove(b);
        assertEquals(List.of(low, high), candidates(index, WORLD, wide));
        assertEquals(List.of(low, FIRST, high), published);
    }

    @Test
    void existenceSearchShortCircuitsAndUsesFallbackOnlyBeyondCellLimit() {
        var index = new ChunkZoneIndex(LIMIT);
        var small = box(0, 0, 0, 31, 0, 0);
        var large = box(0, 0, 0, 2047, 0, 0);
        var wideQuery = box(0, 0, 0, 8191, 0, 0);
        index.add(zone(FIRST, WORLD, small));
        index.add(zone(SECOND, WORLD, large));
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        assertTrue(index.anyCandidate(WORLD, small, id -> {
            calls.incrementAndGet();
            return id.id().equals(SECOND);
        }, () -> { throw new AssertionError(); }));
        assertEquals(1, calls.get());
        assertTrue(index.anyCandidate(WORLD, small, candidate -> FIRST.equals(candidate.id()), () -> { throw new AssertionError(); }));
        var seen = new java.util.HashSet<UUID>();
        assertFalse(index.anyCandidate(WORLD, small, id -> {
            assertTrue(seen.add(id.id()), "Repeated candidate");
            return false;
        }, () -> { throw new AssertionError(); }));
        assertEquals(java.util.Set.of(FIRST, SECOND), seen);
        assertFalse(index.anyCandidate(OTHER, small, id -> { throw new AssertionError(); },
                () -> { throw new AssertionError(); }));
        assertTrue(index.anyCandidate(WORLD, wideQuery, id -> { throw new AssertionError(); }, () -> true));
        assertFalse(index.anyCandidate(WORLD, wideQuery, id -> { throw new AssertionError(); }, () -> false));
    }

    @Test
    void updatePreservesMembershipForEquivalentSpansAndMovesChangedMembership() {
        var index = new ChunkZoneIndex(LIMIT);
        var first = zone(FIRST, WORLD, box(0, 0, 0, 15, 0, 15));
        var same = zone(FIRST, WORLD, box(2, 1, 2, 10, 5, 10));
        var second = zone(FIRST, WORLD, box(32, 0, 0, 47, 0, 15));
        var large = zone(FIRST, WORLD, box(0, 0, 0, 2047, 0, 0));
        var larger = zone(FIRST, WORLD, box(0, 0, 0, 4095, 0, 0));
        var other = zone(FIRST, OTHER, larger.definition().bounds());
        index.add(first);
        index.update(first, same);
        assertEquals(1, index.bucketCount());
        assertEquals(List.of(FIRST), candidates(index, WORLD, first.definition().bounds()));
        index.update(same, second);
        assertEquals(List.of(), candidates(index, WORLD, first.definition().bounds()));
        assertEquals(List.of(FIRST), candidates(index, WORLD, second.definition().bounds()));
        index.update(second, large);
        assertEquals(0, index.bucketCount());
        assertEquals(1, index.largeDimensionCount());
        index.update(large, larger);
        assertEquals(1, index.largeDimensionCount());
        index.update(larger, other);
        assertEquals(List.of(), candidates(index, WORLD, first.definition().bounds()));
        assertEquals(List.of(FIRST), candidates(index, OTHER, first.definition().bounds()));
        index.remove(other);
        assertEquals(0, index.largeDimensionCount());
    }

    @Test
    void directSlotsPublishLatestRecordWithoutReindexingAndDoNotRetainRemovedRecords() {
        var local = box(0, 0, 0, 15, 0, 15);
        var large = box(0, 0, 0, 2047, 0, 0);
        try (var index = new ChunkZoneIndex(1)) {
            var first = zone(FIRST, WORLD, local);
            index.add(first);
            var revised = new SpatialZone(FIRST, OWNER, first.definition(), new Revision(1),
                    Revision.INITIAL, new Revision(1));
            index.update(first, revised);
            assertEquals(1, index.bucketCount());
            assertTrue(index.anyCandidate(WORLD, local, candidate -> {
                org.junit.jupiter.api.Assertions.assertSame(revised, candidate);
                return true;
            }, () -> false));
            var changed = zone(FIRST, WORLD, box(2, 1, 2, 10, 5, 10));
            index.update(revised, changed);
            assertEquals(1, index.bucketCount());
            assertTrue(index.anyCandidate(WORLD, local, candidate -> {
                org.junit.jupiter.api.Assertions.assertSame(changed, candidate);
                return true;
            }, () -> false));
            var expanded = zone(FIRST, WORLD, large);
            index.update(changed, expanded);
            assertEquals(0, index.bucketCount());
            assertEquals(1, index.largeDimensionCount());
            var larger = zone(FIRST, WORLD, box(0, 0, 0, 4095, 0, 0));
            index.update(expanded, larger);
            assertTrue(index.anyCandidate(WORLD, local, candidate -> {
                org.junit.jupiter.api.Assertions.assertSame(larger, candidate);
                return true;
            }, () -> false));
            index.remove(larger);
            var replacement = zone(SECOND, WORLD, local);
            index.add(replacement);
            assertTrue(index.anyCandidate(WORLD, local, candidate -> {
                org.junit.jupiter.api.Assertions.assertSame(replacement, candidate);
                return true;
            }, () -> false));
            assertEquals(0, index.largeDimensionCount());
        }
    }

    @Test
    void registryFiltersYAndMovesBetweenNormalLargeAndDimensionMembership() {
        var world = box(-4096, -64, -4096, 4096, 319, 4096);
        var registry = new SpatialZoneRegistry(Map.of(WORLD, world, OTHER, world),
                Map.of(TYPE, new ZoneType(TYPE, false)), 4, Long.MAX_VALUE);
        var original = registry.create(OWNER, FIRST, def(WORLD, box(-1, 0, -1, -1, 0, -1)))
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        assertEquals(List.of(original), registry.intersecting(WORLD, original.definition().bounds()));
        assertEquals(List.of(), registry.intersecting(WORLD, box(-1, 1, -1, -1, 1, -1)));
        assertEquals(List.of(), registry.intersecting(WORLD, box(-2, 0, -2, -2, 0, -2)));
        var wide = box(-1000, 0, -1000, 1000, 0, 1000);
        var large = registry.edit(OWNER, FIRST, original.revision(), def(OTHER, wide))
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        assertEquals(List.of(), registry.intersecting(WORLD, world));
        assertEquals(List.of(large), registry.intersecting(OTHER, world));
        assertEquals(List.of(large), registry.intersecting(OTHER, original.definition().bounds()));
        assertEquals(List.of(), registry.intersecting(OTHER, box(1001, 0, 0, 1001, 0, 0)));
        var refreshed = registry.refresh(OWNER, FIRST, large.revision())
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        assertEquals(List.of(refreshed), registry.intersecting(OTHER, wide));
        var small = registry.edit(OWNER, FIRST, refreshed.revision(), original.definition())
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        assertEquals(List.of(), registry.intersecting(OTHER, wide));
        assertEquals(List.of(small), registry.intersecting(WORLD, world));
        assertEquals(List.of(small), registry.intersecting(WORLD, original.definition().bounds()));
        assertTrue(registry.remove(OWNER, FIRST, small.revision()).isOk());
        assertEquals(List.of(), registry.intersecting(WORLD, world));
        assertEquals(List.of(), registry.intersecting(WORLD, original.definition().bounds()));
    }

    private static ZoneDefinition randomDefinition(Random random) {
        int x = random.nextInt(-2048, 2048);
        int z = random.nextInt(-2048, 2048);
        int y = random.nextInt(-32, 32);
        int width = random.nextBoolean() ? random.nextInt(1, 64) : random.nextInt(128, 512);
        return def(random.nextBoolean() ? WORLD : OTHER, box(x, y, z, x + width, y + 3, z + width));
    }

    private static boolean intersects(Cuboid a, Cuboid b) {
        // Independent interval oracle: no use of Cuboid.intersects or chunk conversion.
        return Math.max(a.min().x(), b.min().x()) <= Math.min(a.max().x(), b.max().x())
                && Math.max(a.min().y(), b.min().y()) <= Math.min(a.max().y(), b.max().y())
                && Math.max(a.min().z(), b.min().z()) <= Math.min(a.max().z(), b.max().z());
    }

    @Test
    void randomizedChurnMatchesIndependentBruteForceAfterEveryMutation() {
        var world = box(-4096, -64, -4096, 4096, 319, 4096);
        var registry = new SpatialZoneRegistry(Map.of(WORLD, world, OTHER, world),
                Map.of(TYPE, new ZoneType(TYPE, false)), LIMIT, Long.MAX_VALUE);
        var expected = new TreeMap<UUID, SpatialZone>();
        var random = new Random(SEED);
        for (int round = 0; round < ROUNDS; round++) {
            var id = new UUID(0, random.nextInt(LIMIT));
            var previous = expected.get(id);
            if (previous == null) {
                expected.put(id, registry.create(OWNER, id, randomDefinition(random))
                        .unwrapOrElse(error -> { throw new AssertionError(error); }));
            } else {
                switch (random.nextInt(4)) {
                    case 0 -> {
                        assertEquals(previous, registry.remove(OWNER, id, previous.revision())
                                .unwrapOrElse(error -> { throw new AssertionError(error); }));
                        expected.remove(id);
                    }
                    case 1 -> expected.put(id, registry.refresh(OWNER, id, previous.revision())
                            .unwrapOrElse(error -> { throw new AssertionError(error); }));
                    case 2 -> expected.put(id, registry.edit(OWNER, id, previous.revision(), randomDefinition(random))
                            .unwrapOrElse(error -> { throw new AssertionError(error); }));
                    default -> assertFalse(registry.edit(OWNER, id, Revision.INITIAL, randomDefinition(random)).isOk());
                }
            }
            assertEquals(List.copyOf(expected.values()), registry.snapshot());
            var query = randomDefinition(random);
            assertEquals(expected.values().stream().filter(zone -> zone.definition().dimension().equals(query.dimension()))
                    .filter(zone -> intersects(zone.definition().bounds(), query.bounds())).toList(),
                    registry.intersecting(query.dimension(), query.bounds()));
            // Query the actual changed zone, not only random empty areas.
            var changed = expected.get(id);
            if (changed != null) {
                var definition = changed.definition();
                assertEquals(expected.values().stream().filter(zone -> zone.definition().dimension().equals(definition.dimension()))
                        .filter(zone -> intersects(zone.definition().bounds(), definition.bounds())).toList(),
                        registry.intersecting(definition.dimension(), definition.bounds()));
            }
        }
    }
}
