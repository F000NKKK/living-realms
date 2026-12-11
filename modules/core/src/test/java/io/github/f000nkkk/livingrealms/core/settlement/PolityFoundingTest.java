package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneDefinition;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneMutationError;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class PolityFoundingTest {

    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId OTHER = new NamespacedId("minecraft", "the_nether");
    private static final NamespacedId CAPITAL = new NamespacedId("livingrealms", "capital_territory");
    private static final NamespacedId DEPENDENT = new NamespacedId("livingrealms", "dependent_territory");
    private static final UUID OWNER = new UUID(0, 1);
    private static final UUID GUEST = new UUID(0, 2);
    private static final UUID FIRST = new UUID(0, 3);
    private static final UUID CHILD = new UUID(0, 4);
    private static final UUID OTHER_CAPITAL = new UUID(0, 5);
    private static final UUID DIAGNOSTIC = new UUID(0, 6);
    private static final UUID UNKNOWN = new UUID(0, 7);
    private static final BlockPoint CENTER = new BlockPoint(0, 64, 0);
    private static final BlockPoint NEXT = new BlockPoint(144, 64, 0);
    private static final Cuboid WORLD_BOUNDS = new Cuboid(new BlockPoint(-224, -64, -224),
            new BlockPoint(223, 319, 223));
    private static final Map<NamespacedId, Cuboid> WORLDS = Map.of(WORLD, WORLD_BOUNDS, OTHER, WORLD_BOUNDS);
    private static final int CAPACITY = 4;

    @TempDir
    Path directory;

    private static MemoryBudget budget() {
        return new MemoryBudget(SettlementRegistry.memoryBytes(CAPACITY));
    }

    @Test
    void capitalAndDependentFoundingShareIdentityAcrossReload() throws IOException {
        var budget = budget();
        var path = directory.resolve("settlements.lrzn");
        try (var registry = SettlementArchiveFile.open(path, WORLDS, CAPACITY, budget).ok().toOptional().orElseThrow()) {
            assertTrue(registry.capitalOf(OWNER).isNone());
            assertTrue(registry.polityOf(UNKNOWN).isNone());
            assertTrue(registry.found(DIAGNOSTIC, OWNER, OTHER, NEXT).isOk());
            assertTrue(registry.polityOf(DIAGNOSTIC).isNone());
            assertTrue(registry.foundDependent(CHILD, OWNER, WORLD, NEXT).isErrAnd(ZoneMutationError.NOT_FOUND::equals));
            assertEquals(1, registry.count());
            assertTrue(registry.foundCapital(FIRST, OWNER, WORLD, CENTER).isOk());
            assertEquals(FIRST, registry.markerAt(WORLD, CENTER).toOptional().orElseThrow().id());
            assertTrue(registry.markerAt(WORLD, new BlockPoint(0, 65, 0)).isNone());
            assertTrue(registry.markerAt(WORLD, new BlockPoint(1, 64, 0)).isNone());
            assertTrue(registry.markerAt(OTHER, NEXT).isNone());
            assertTrue(registry.markerAt(WORLD, new BlockPoint(-50, 64, 0)).isNone());
            assertEquals(FIRST, registry.capitalOf(OWNER).toOptional().orElseThrow());
            assertEquals(FIRST, registry.polityOf(FIRST).toOptional().orElseThrow());
            assertTrue(registry.capitalOf(GUEST).isNone());
            assertTrue(registry.foundCapital(UNKNOWN, OWNER, OTHER, CENTER).isErrAnd(ZoneMutationError.FORBIDDEN::equals));
            assertTrue(registry.foundDependent(CHILD, GUEST, WORLD, NEXT).isErrAnd(ZoneMutationError.NOT_FOUND::equals));
            assertTrue(registry.foundDependent(CHILD, OWNER, WORLD, CENTER).isErrAnd(ZoneMutationError.OVERLAP::equals));
            var childAnchor = new BlockPoint(144, 72, 0);
            assertTrue(registry.foundDependent(CHILD, OWNER, WORLD, childAnchor).isOk());
            assertEquals(CHILD, registry.markerAt(WORLD, childAnchor).toOptional().orElseThrow().id());
            assertEquals(FIRST, registry.polityOf(CHILD).toOptional().orElseThrow());
            assertEquals(FIRST, registry.capitalOf(OWNER).toOptional().orElseThrow());
            assertTrue(registry.foundCapital(OTHER_CAPITAL, GUEST, WORLD, NEXT).isErrAnd(ZoneMutationError.OVERLAP::equals));
            assertTrue(registry.foundDependent(OTHER_CAPITAL, OWNER, OTHER, NEXT).isErrAnd(ZoneMutationError.OVERLAP::equals));
            assertTrue(registry.foundCapital(OTHER_CAPITAL, GUEST, OTHER, CENTER).isOk());
            assertEquals(OTHER_CAPITAL, registry.capitalOf(GUEST).toOptional().orElseThrow());
            assertEquals(OTHER_CAPITAL, registry.polityOf(OTHER_CAPITAL).toOptional().orElseThrow());
            assertEquals(CAPACITY, registry.count());
            assertEquals(new Revision(4), registry.revision());
            SettlementArchiveFile.save(path, registry.archive());
        }
        assertEquals(0, budget.reservedBytes());
        try (var registry = SettlementArchiveFile.open(path, WORLDS, CAPACITY, budget).ok().toOptional().orElseThrow()) {
            assertEquals(FIRST, registry.capitalOf(OWNER).toOptional().orElseThrow());
            assertEquals(FIRST, registry.polityOf(CHILD).toOptional().orElseThrow());
            assertEquals(CHILD, registry.markerAt(WORLD, new BlockPoint(144, 72, 0)).toOptional().orElseThrow().id());
            assertTrue(registry.markerAt(WORLD, NEXT).isNone());
            assertEquals(OTHER_CAPITAL, registry.capitalOf(GUEST).toOptional().orElseThrow());
            assertTrue(registry.polityOf(DIAGNOSTIC).isNone());
            assertTrue(registry.foundCapital(UNKNOWN, OWNER, OTHER, CENTER).isErrAnd(ZoneMutationError.FORBIDDEN::equals));
            assertEquals(new Revision(4), registry.revision());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void foundingPreviewIsReadOnlyAndMatchesCommittedTerritory() {
        var budget = budget();
        try (var registry = SettlementRegistry.create(WORLDS, CAPACITY, budget).ok().toOptional().orElseThrow()) {
            assertEquals(ZoneMutationError.NOT_FOUND,
                    registry.previewFounding(OWNER, WORLD, CENTER, false).err().toOptional().orElseThrow());
            var preview = registry.previewFounding(OWNER, WORLD, CENTER, true).ok().toOptional().orElseThrow();
            assertEquals(new BlockPoint(-64, -64, -64), preview.min());
            assertEquals(new BlockPoint(79, 319, 79), preview.max());
            assertEquals(0, registry.count());
            assertEquals(Revision.INITIAL, registry.revision());
            assertEquals(preview, registry.foundCapital(FIRST, OWNER, WORLD, CENTER).ok().toOptional().orElseThrow().territory());
            assertEquals(ZoneMutationError.FORBIDDEN,
                    registry.previewFounding(OWNER, OTHER, CENTER, true).err().toOptional().orElseThrow());
            assertEquals(ZoneMutationError.OVERLAP,
                    registry.previewFounding(OWNER, WORLD, new BlockPoint(128, 64, 0), false).err().toOptional().orElseThrow());
            assertEquals(ZoneMutationError.OVERLAP,
                    registry.previewFounding(GUEST, WORLD, CENTER, true).err().toOptional().orElseThrow());
            var overlapping = new BlockPoint(128, 64, 0);
            var candidate = registry.foundingBounds(WORLD, overlapping).ok().toOptional().orElseThrow();
            assertEquals(new BlockPoint(64, -64, -64), candidate.min());
            assertEquals(new BlockPoint(207, 319, 79), candidate.max());
            var adjacent = new BlockPoint(144, 64, 0);
            assertEquals(registry.foundingBounds(WORLD, adjacent),
                    registry.previewFounding(OWNER, WORLD, adjacent, false));
            assertTrue(registry.previewFounding(OWNER, WORLD, NEXT, false).isOk());
            assertTrue(registry.previewFounding(GUEST, OTHER, CENTER, true).isOk());
            assertEquals(ZoneMutationError.OUT_OF_BOUNDS,
                    registry.previewFounding(GUEST, WORLD, new BlockPoint(220, 64, 0), true).err().toOptional().orElseThrow());
            assertEquals(ZoneMutationError.UNKNOWN_DIMENSION,
                    registry.previewFounding(GUEST, new NamespacedId("test", "missing"), CENTER, true).err().toOptional().orElseThrow());
            assertEquals(1, registry.count());
            assertEquals(new Revision(1), registry.revision());
            assertThrows(NullPointerException.class, () -> registry.previewFounding(null, WORLD, CENTER, true));
            assertThrows(NullPointerException.class, () -> registry.previewFounding(OWNER, null, CENTER, true));
            assertThrows(NullPointerException.class, () -> registry.previewFounding(OWNER, WORLD, null, true));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void rejectsDuplicateCapitalAndOrphanDependentBeforeAllocating() {
        var budget = budget();
        var capital = entry(FIRST, OWNER, CAPITAL, CENTER, 1);
        var duplicate = entry(OTHER_CAPITAL, OWNER, CAPITAL, NEXT, 2);
        var orphan = entry(CHILD, GUEST, DEPENDENT, NEXT, 2);
        assertTrue(SettlementRegistry.restore(archive(new Revision(2), List.of(capital, duplicate)),
                WORLDS, CAPACITY, budget).isErrAnd(ZoneMutationError.FORBIDDEN::equals));
        assertTrue(SettlementRegistry.restore(archive(new Revision(2), List.of(capital, orphan)),
                WORLDS, CAPACITY, budget).isErrAnd(ZoneMutationError.NOT_FOUND::equals));
        assertEquals(0, budget.peakBytes());
        assertEquals(0, budget.reservedBytes());
        var overlapping = entry(CHILD, OWNER, DEPENDENT, CENTER, 2);
        assertTrue(SettlementRegistry.restore(archive(new Revision(2), List.of(capital, overlapping)),
                WORLDS, CAPACITY, budget).isErrAnd(ZoneMutationError.OVERLAP::equals));
        assertEquals(0, budget.reservedBytes());
        // Restore is independent of list order; a child may precede its capital.
        var child = entry(CHILD, OWNER, DEPENDENT, NEXT, 2);
        try (var registry = SettlementRegistry.restore(archive(new Revision(2), List.of(child, capital)),
                WORLDS, CAPACITY, budget).ok().toOptional().orElseThrow()) {
            assertEquals(FIRST, registry.polityOf(CHILD).toOptional().orElseThrow());
        }
        assertEquals(0, budget.reservedBytes());
    }

    private static SettlementArchive archive(Revision revision, List<SpatialZone> zones) {
        return new SettlementArchive(revision, zones.stream().map(zone -> {
            var bounds = zone.definition().bounds();
            return new SettlementArchive.Entry(zone, new BlockPoint(
                    bounds.min().x() + SettlementRegistry.EXISTING_CENTERED_RADIUS, 64,
                    bounds.min().z() + SettlementRegistry.EXISTING_CENTERED_RADIUS));
        }).toList());
    }

    private static SpatialZone entry(UUID id, UUID founder, NamespacedId type, BlockPoint center, long revision) {
        int radius = SettlementRegistry.EXISTING_CENTERED_RADIUS;
        var bounds = new Cuboid(new BlockPoint(center.x() - radius, WORLD_BOUNDS.min().y(), center.z() - radius),
                new BlockPoint(center.x() + radius, WORLD_BOUNDS.max().y(), center.z() + radius));
        return new SpatialZone(id, founder, new ZoneDefinition(WORLD, type, bounds),
                new Revision(revision), new Revision(revision), Revision.INITIAL);
    }

    @Test
    void rejectedFoundingDoesNotConsumeIdentityOrRevision() {
        var budget = budget();
        try (var registry = SettlementRegistry.create(WORLDS, CAPACITY, budget).ok().toOptional().orElseThrow()) {
            assertTrue(registry.foundCapital(FIRST, OWNER, WORLD, new BlockPoint(220, 64, 0))
                    .isErrAnd(ZoneMutationError.OUT_OF_BOUNDS::equals));
            assertTrue(registry.capitalOf(OWNER).isNone());
            assertEquals(Revision.INITIAL, registry.revision());
            assertTrue(registry.foundCapital(FIRST, OWNER, WORLD, CENTER).isOk());
            assertTrue(registry.foundDependent(FIRST, OWNER, WORLD, NEXT).isErrAnd(ZoneMutationError.DUPLICATE_ID::equals));
            assertEquals(new Revision(1), registry.revision());
            assertThrows(NullPointerException.class, () -> registry.foundCapital(null, OWNER, WORLD, CENTER));
            assertThrows(NullPointerException.class, () -> registry.foundCapital(CHILD, null, WORLD, CENTER));
            assertThrows(NullPointerException.class, () -> registry.foundCapital(CHILD, OWNER, null, CENTER));
            assertThrows(NullPointerException.class, () -> registry.foundCapital(CHILD, OWNER, WORLD, null));
            assertThrows(NullPointerException.class, () -> registry.foundDependent(null, OWNER, WORLD, CENTER));
            assertThrows(NullPointerException.class, () -> registry.foundDependent(CHILD, null, WORLD, CENTER));
            assertThrows(NullPointerException.class, () -> registry.foundDependent(CHILD, OWNER, null, CENTER));
            assertThrows(NullPointerException.class, () -> registry.foundDependent(CHILD, OWNER, WORLD, null));
            assertThrows(NullPointerException.class, () -> registry.capitalOf(null));
        }
        assertEquals(0, budget.reservedBytes());
    }
}
