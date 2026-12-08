package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.KnowledgeArchiveFile;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleBlockState;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleProvenance;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepository;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneType;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class PersistentKnowledgeTest {

    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId ROAD = new NamespacedId("test", "road");
    private static final UUID OWNER = new UUID(0, 100);
    private static final UUID ID = new UUID(0, 1);
    private static final Cuboid BOUNDS = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(1, 0, 0));
    private static final SampleBlockState STONE = new SampleBlockState(new NamespacedId("test", "stone"), Map.of());
    private static final int TICK_LIMIT = 2 * SampleArchiveCodec.MAX_BLOCKS;

    @TempDir
    Path directory;

    private WorldZoneSession zones() throws IOException {
        return WorldZoneSession.open(directory.resolve("zones.lrzn"), Map.of(WORLD, BOUNDS),
                Map.of(ROAD, new ZoneType(ROAD, false)), 4, 2);
    }

    private static SampleCaptureService open(Path path, WorldZoneSession zones, MemoryBudget budget) {
        return SampleCaptureService.open(path, zones, budget, TICK_LIMIT)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static RealmZoneTargets.Target target(SpatialZone zone) {
        return new RealmZoneTargets.Target(zone.id(), zone.definition().dimension(), zone.revision());
    }

    private static void capture(SampleCaptureService service, PlayerZoneAccess access, SpatialZone zone) {
        assertTrue(service.capture(access, target(zone), ignored -> true, (x, y, z) -> some(STONE))
                .isOkAnd(zone::equals));
    }

    @Test
    void restartRestoresEvidenceAndDirtyWatermarkOnlyAdvancesOnSuccessfulSave() throws IOException {
        var path = directory.resolve("knowledge.lrkr");
        var budget = new MemoryBudget(16);
        SpatialZone original;
        try (var zones = zones(); var service = open(path, zones, budget)) {
            assertFalse(service.isDirty());
            assertTrue(service.save(path).isOk());
            assertFalse(Files.exists(path));
            var access = zones.access(OWNER, WORLD);
            original = access.create(ID, ROAD, BOUNDS).unwrapOrElse(error -> { throw new AssertionError(error); });
            capture(service, access, original);
            assertTrue(service.isDirty());
            assertTrue(service.save(directory.resolve("missing-parent").resolve("file"))
                    .isErrAnd(KnowledgeArchiveFile.FileError.IO::equals));
            assertTrue(service.isDirty());
            zones.save();
            assertTrue(service.save(path).isOk());
            assertFalse(service.isDirty());
            assertEquals(8L, budget.reservedBytes());
            assertTrue(service.save(path).isOk());
        }
        assertEquals(0L, budget.reservedBytes());
        try (var zones = zones(); var service = open(path, zones, budget)) {
            var access = zones.access(OWNER, WORLD);
            assertFalse(service.isDirty());
            assertEquals(8L, budget.reservedBytes());
            var duplicate = new SampleCaptureService.StoreFailure(SampleRepository.StoreError.STALE_REVISION);
            assertTrue(service.capture(access, target(original), ignored -> true, (x, y, z) -> some(STONE))
                    .isErrAnd(duplicate::equals));
            assertFalse(service.isDirty());
            var refreshed = access.refresh(ID, original.revision()).unwrapOrElse(error -> { throw new AssertionError(error); });
            capture(service, access, refreshed);
            assertTrue(service.isDirty());
            zones.save();
            assertTrue(service.save(path).isOk());
            assertFalse(service.isDirty());
        }
        assertEquals(0L, budget.reservedBytes());
    }

    @Test
    void conflictAndCorruptionRefuseStartupAndLeaveArchiveUntouched() throws IOException {
        var path = directory.resolve("knowledge.lrkr");
        var budget = new MemoryBudget(16);
        SpatialZone source;
        try (var zones = zones(); var service = open(path, zones, budget)) {
            var access = zones.access(OWNER, WORLD);
            source = access.create(ID, ROAD, BOUNDS).unwrapOrElse(error -> { throw new AssertionError(error); });
            capture(service, access, source);
            // Deliberately omit the zone checkpoint: knowledge must not restore ahead of its authority.
            assertTrue(service.save(path).isOk());
        }
        assertEquals(0L, budget.reservedBytes());
        byte[] before = Files.readAllBytes(path);
        try (var zones = zones()) {
            var conflict = new SampleCaptureService.ProvenanceFailure(
                    new SampleProvenance.Failure(ID, SampleProvenance.Conflict.INVALID_REVISIONS));
            assertTrue(SampleCaptureService.open(path, zones, budget, TICK_LIMIT).isErrAnd(conflict::equals));
            assertEquals(0L, budget.reservedBytes());
            assertArrayEquals(before, Files.readAllBytes(path));
            before[before.length - 1] ^= 1;
            Files.write(path, before);
            assertTrue(SampleCaptureService.open(path, zones, budget, TICK_LIMIT)
                    .isErrAnd(error -> error instanceof SampleCaptureService.FileFailure));
            assertArrayEquals(before, Files.readAllBytes(path));
            assertEquals(0L, budget.reservedBytes());
        }
    }

    @Test
    void persistentBoundaryGuardsAndClosedService() throws IOException {
        var path = directory.resolve("knowledge.lrkr");
        var budget = new MemoryBudget(16);
        try (var zones = zones(); var service = open(path, zones, budget)) {
            assertThrows(NullPointerException.class, () -> SampleCaptureService.open(path, null, budget, TICK_LIMIT));
            assertThrows(NullPointerException.class, () -> service.save(null));
            assertThrows(NullPointerException.class, () -> new SampleCaptureService.FileFailure(null));
            assertThrows(NullPointerException.class, () -> new SampleCaptureService.ProvenanceFailure(null));
            service.close();
            assertThrows(IllegalStateException.class, service::isDirty);
            assertThrows(IllegalStateException.class, () -> service.save(path));
        }
    }
}
