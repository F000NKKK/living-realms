package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import io.github.f000nkkk.livingrealms.foundation.async.SingleFlight;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;
import io.github.f000nkkk.livingrealms.core.knowledge.KnowledgeArchiveCodec;

import io.github.f000nkkk.livingrealms.core.knowledge.KnowledgeArchiveFile;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleBlockState;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleProvenance;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepository;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepeat;
import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan;
import io.github.f000nkkk.livingrealms.core.knowledge.RepeatingSampleProfile;
import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialDemand;
import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialAvailability;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneType;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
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
    void periodicCheckpointOrdersWritesAndRetriesOnlyAtNextInterval() throws IOException {
        var zoneFolder = directory.resolve("zones");
        var knowledgeFolder = directory.resolve("knowledge");
        var zonePath = zoneFolder.resolve("zones.lrzn");
        var knowledgePath = knowledgeFolder.resolve("knowledge.lrkr");
        var budget = new MemoryBudget(16);
        var dimensions = Map.of(WORLD, BOUNDS);
        var types = Map.of(ROAD, new ZoneType(ROAD, false));
        var cadence = new ZoneAutosave(2);
        try (var zones = WorldZoneSession.open(zonePath, dimensions, types, 4, 2);
                var service = open(knowledgePath, zones, budget)) {
            // A clean checkpoint performs no writes, even with missing directories.
            cadence.tick(zones, service, knowledgePath);
            cadence.tick(zones, service, knowledgePath);
            assertFalse(Files.exists(zonePath));
            assertFalse(Files.exists(knowledgePath));
            var access = zones.access(OWNER, WORLD);
            var original = access.create(ID, ROAD, BOUNDS)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            capture(service, access, original);
            Files.createDirectory(knowledgeFolder);
            cadence.tick(zones, service, knowledgePath);
            assertThrows(IOException.class, () -> cadence.tick(zones, service, knowledgePath));
            assertTrue(zones.isDirty());
            assertTrue(service.isDirty());
            assertFalse(Files.exists(knowledgePath));
            Files.createDirectory(zoneFolder);
            Files.delete(knowledgeFolder);
            cadence.tick(zones, service, knowledgePath);
            assertFalse(Files.exists(zonePath));
            // Zone checkpoint now succeeds, but knowledge cannot be written.
            assertThrows(IOException.class, () -> cadence.tick(zones, service, knowledgePath));
            assertFalse(zones.isDirty());
            assertTrue(service.isDirty());
            assertTrue(Files.exists(zonePath));
            assertFalse(Files.exists(knowledgePath));
            Files.createDirectory(knowledgeFolder);
            cadence.tick(zones, service, knowledgePath);
            assertFalse(Files.exists(knowledgePath));
            cadence.tick(zones, service, knowledgePath);
            assertFalse(zones.isDirty());
            assertFalse(service.isDirty());
            assertTrue(Files.exists(knowledgePath));
            assertEquals(8L, budget.reservedBytes());
            // Simulate process restart at the last successful periodic checkpoint.
            try (var reopened = WorldZoneSession.open(zonePath, dimensions, types, 4, 2);
                    var restored = open(knowledgePath, reopened, budget)) {
                assertFalse(restored.isDirty());
                assertEquals(16L, budget.reservedBytes());
                assertTrue(reopened.access(OWNER, WORLD).inspect(ID).isSomeAnd(original::equals));
            }
            assertEquals(8L, budget.reservedBytes());
            // Clean checkpoint cannot rewrite either deliberately removed file.
            Files.delete(zonePath);
            Files.delete(knowledgePath);
            cadence.tick(zones, service, knowledgePath);
            cadence.tick(zones, service, knowledgePath);
            assertFalse(Files.exists(zonePath));
            assertFalse(Files.exists(knowledgePath));
            assertThrows(NullPointerException.class, () -> cadence.tick(null, service, knowledgePath));
            assertThrows(NullPointerException.class, () -> cadence.tick(zones, null, knowledgePath));
            assertThrows(NullPointerException.class, () -> cadence.tick(zones, service, null));
            assertThrows(NullPointerException.class, () -> zones.save(null, knowledgePath));
            assertThrows(NullPointerException.class, () -> zones.save(service, null));
        }
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, budget.snapshot().activeReservations());
    }

    @Test
    void checkpointAcknowledgementCannotClearNewerOrForeignGeneration() throws IOException {
        var path = directory.resolve("knowledge.lrkr");
        var budget = new MemoryBudget(16);
        var staging = new MemoryBudget(4096);
        var flight = new SingleFlight<Result<Unit, KnowledgeArchiveFile.Failure>>();
        try (var zones = zones(); var service = open(path, zones, budget);
                var foreign = new SampleCaptureService(new MemoryBudget(8), 2, 4, 1, 1)) {
            assertTrue(service.prepareCheckpoint(staging).isOkAnd(value -> value.isNone()));
            assertThrows(NullPointerException.class, () -> service.prepareCheckpoint(null));
            assertThrows(NullPointerException.class, () -> service.acknowledgeCheckpoint(null));
            var access = zones.access(OWNER, WORLD);
            var original = access.create(ID, ROAD, BOUNDS)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            capture(service, access, original);
            assertTrue(service.prepareCheckpoint(new MemoryBudget(0))
                    .isErrAnd(KnowledgeArchiveCodec.ArchiveError.MEMORY_CAPACITY::equals));
            assertTrue(service.isDirty());
            var first = service.prepareCheckpoint(staging)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })
                    .unwrapOrElse(() -> { throw new AssertionError("Missing checkpoint"); });
            try (first) {
                capture(foreign, access, original);
                foreign.acknowledgeCheckpoint(first.generation());
                assertTrue(foreign.isDirty());
                zones.save();
                assertTrue(flight.submit(() -> {
                    try (first) {
                        return first.snapshot().write(path);
                    }
                }));
                var refreshed = access.refresh(ID, original.revision())
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                capture(service, access, refreshed);
                assertTrue(flight.await().isSomeAnd(Result::isOk));
                service.acknowledgeCheckpoint(first.generation());
                assertTrue(service.isDirty());
                assertEquals(0L, staging.reservedBytes());
                zones.save();
                var latest = service.prepareCheckpoint(staging)
                        .unwrapOrElse(error -> { throw new AssertionError(error); })
                        .unwrapOrElse(() -> { throw new AssertionError("Missing checkpoint"); });
                try (latest) {
                    assertTrue(latest.snapshot().write(directory.resolve("missing").resolve("file")).isErr());
                    assertTrue(service.isDirty());
                    assertTrue(flight.submit(() -> {
                        try (latest) {
                            return latest.snapshot().write(path);
                        }
                    }));
                    assertTrue(flight.await().isSomeAnd(Result::isOk));
                    service.acknowledgeCheckpoint(latest.generation());
                    assertFalse(service.isDirty());
                    assertEquals(0L, staging.reservedBytes());
                }
            }
            assertTrue(service.prepareCheckpoint(staging).isOkAnd(value -> value.isNone()));
            service.close();
            assertThrows(IllegalStateException.class, () -> service.prepareCheckpoint(staging));
            assertThrows(IllegalStateException.class, () -> service.acknowledgeCheckpoint(first.generation()));
        }
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, staging.reservedBytes());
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

    @Test
    void previewUsesPairedWorldAndReleasesTemporaryProfile() throws IOException {
        var path = directory.resolve("knowledge.lrkr");
        var budget = new MemoryBudget(16);
        var axis = SampleRepeat.Axis.X;
        try (var zones = zones(); var service = open(path, zones, budget);
                var standalone = new SampleCaptureService(new MemoryBudget(8), 2, 4, 1, 1)) {
            var access = zones.access(OWNER, WORLD);
            var original = access.create(ID, ROAD, BOUNDS).unwrapOrElse(error -> { throw new AssertionError(error); });
            var request = target(original);
            assertTrue(standalone.preview(OWNER, WORLD, request, ignored -> true, BOUNDS, axis, 2)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.WORLD_UNAVAILABLE::equals));
            assertTrue(service.preview(new UUID(0, 99), WORLD, request, ignored -> true, BOUNDS, axis, 2)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.SOURCE_UNAVAILABLE::equals));
            assertTrue(service.preview(OWNER, ROAD, request, ignored -> true, BOUNDS, axis, 2)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.SOURCE_UNAVAILABLE::equals));
            assertTrue(service.preview(OWNER, WORLD, request, ignored -> false, BOUNDS, axis, 2)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.SOURCE_UNAVAILABLE::equals));
            assertTrue(service.preview(OWNER, WORLD, request, ignored -> true, BOUNDS, axis, 2)
                    .isErrAnd(new SampleCaptureService.ProfileRejected(SampleRepository.ProfileError.SAMPLE_UNAVAILABLE)::equals));
            capture(service, access, original);
            assertTrue(service.preview(OWNER, WORLD, request, ignored -> true, BOUNDS, axis, 2)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.TICK_CAPACITY::equals));
            service.nextTick();
            assertTrue(service.preview(OWNER, WORLD, request, ignored -> true, BOUNDS, axis, 3)
                    .isErrAnd(new SampleCaptureService.PlanRejected(StraightSamplePlan.Error.OUTSIDE_BOUNDS)::equals));
            assertEquals(8, budget.reservedBytes());
            service.nextTick();
            var preview = service.preview(OWNER, WORLD, request, ignored -> true, BOUNDS, axis, 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(original, preview.source());
            assertEquals(BOUNDS, preview.bounds());
            assertEquals(1, preview.period());
            assertEquals(1, preview.width());
            assertEquals(1, preview.height());
            assertEquals(2, preview.cellCount());
            assertEquals(java.util.List.of(new RepeatingSampleProfile.StateCount(STONE, 2)), preview.states());
            assertEquals(8, budget.reservedBytes());
            assertEquals(1, budget.snapshot().activeReservations());
            zones.save(service, path);
            assertFalse(service.isDirty());
            service.nextTick();
            var refreshed = access.refresh(ID, original.revision())
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertTrue(service.preview(OWNER, WORLD, request, ignored -> true, BOUNDS, axis, 2)
                    .isErrAnd(new SampleCaptureService.ProfileRejected(SampleRepository.ProfileError.STALE_ZONE)::equals));
            service.nextTick();
            assertTrue(service.preview(OWNER, WORLD, target(refreshed), ignored -> true, BOUNDS, axis, 2)
                    .isErrAnd(new SampleCaptureService.ProfileRejected(SampleRepository.ProfileError.STALE_SAMPLE)::equals));
            assertFalse(service.isDirty());
            assertEquals(8, budget.reservedBytes());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void previewCountBudgetRefusalReleasesMotif() throws IOException {
        var bounds = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(1, 1, 0));
        var budget = new MemoryBudget(24);
        try (var zones = WorldZoneSession.open(directory.resolve("wide.lrzn"), Map.of(WORLD, bounds),
                    Map.of(ROAD, new ZoneType(ROAD, false)), 4, 4);
                var service = open(directory.resolve("wide.lrkr"), zones, budget)) {
            var access = zones.access(OWNER, WORLD);
            var original = access.create(ID, ROAD, bounds).unwrapOrElse(error -> { throw new AssertionError(error); });
            var request = target(original);
            assertTrue(service.capture(access, request, ignored -> true,
                    (x, y, z) -> some(y == 0 ? STONE : new SampleBlockState(STONE.block(), Map.of("variant", "upper")))).isOk());
            assertEquals(16, budget.reservedBytes());
            assertTrue(service.preview(OWNER, WORLD, request, ignored -> true, bounds, SampleRepeat.Axis.X, 2)
                    .isErrAnd(error -> error instanceof SampleCaptureService.PreviewMemory));
            assertEquals(16, budget.reservedBytes());
            assertEquals(1, budget.snapshot().activeReservations());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void surveysOwnedDestinationInBoundedBatchesAndRefusesStaleEvidence() throws IOException {
        var siteId = new UUID(0, 2);
        var site = new Cuboid(new BlockPoint(10, 0, 0), new BlockPoint(609, 0, 0));
        var worldBounds = new Cuboid(BOUNDS.min(), site.max());
        var budget = new MemoryBudget(16);
        var axis = SampleRepeat.Axis.X;
        var air = new SampleBlockState(new NamespacedId("minecraft", "air"), Map.of());
        try (var zones = WorldZoneSession.open(directory.resolve("survey.lrzn"), Map.of(WORLD, worldBounds),
                    Map.of(ROAD, new ZoneType(ROAD, false)), 4, 600);
                var service = open(directory.resolve("survey.lrkr"), zones, budget);
                var standalone = new SampleCaptureService(new MemoryBudget(8), 2, 4, 1, 1)) {
            var access = zones.access(OWNER, WORLD);
            var original = access.create(ID, ROAD, BOUNDS).unwrapOrElse(error -> { throw new AssertionError(error); });
            var targetZone = access.create(siteId, ROAD, site).unwrapOrElse(error -> { throw new AssertionError(error); });
            var source = target(original);
            var destination = target(targetZone);
            capture(service, access, original);
            var reads = new java.util.concurrent.atomic.AtomicInteger();
            io.github.f000nkkk.livingrealms.core.knowledge.BlockSample.Reader reader = (x, y, z) -> {
                assertEquals(10 + reads.getAndIncrement(), x);
                assertEquals(0, y);
                assertEquals(0, z);
                return x % 2 == 0 ? some(air) : none();
            };
            assertTrue(standalone.survey(OWNER, WORLD, source, destination, ignored -> true, axis, 600, 0, reader, air::equals)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.WORLD_UNAVAILABLE::equals));
            assertTrue(service.survey(OWNER, ROAD, source, destination, ignored -> true, axis, 600, 0, reader, air::equals)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.DESTINATION_UNAVAILABLE::equals));
            assertTrue(service.survey(new UUID(0, 99), WORLD, source, destination, ignored -> true, axis, 600, 0, reader, air::equals)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.DESTINATION_UNAVAILABLE::equals));
            assertTrue(service.survey(OWNER, WORLD, source, destination, original::equals, axis, 600, 0, reader, air::equals)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.DESTINATION_UNAVAILABLE::equals));
            service.nextTick();
            var stale = new RealmZoneTargets.Target(siteId, WORLD, original.revision());
            assertTrue(service.survey(OWNER, WORLD, source, stale, ignored -> true, axis, 600, 0, reader, air::equals)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.DESTINATION_STALE::equals));
            assertEquals(0, reads.get());
            service.nextTick();
            var first = service.survey(OWNER, WORLD, source, destination, ignored -> true, axis, 600, 0, reader, air::equals)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(new SampleCaptureService.Survey(600,
                    new StraightSamplePlan.Inspection(0, 512, 0, 256, 0, 0, 256)), first);
            assertEquals(512, reads.get());
            assertTrue(service.preview(OWNER, WORLD, source, ignored -> true, site, axis, 600)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.TICK_CAPACITY::equals));
            service.nextTick();
            var last = service.survey(OWNER, WORLD, source, destination, ignored -> true, axis, 600, 512, reader, air::equals)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(new SampleCaptureService.Survey(600,
                    new StraightSamplePlan.Inspection(512, 600, 0, 44, 0, 0, 44)), last);
            assertEquals(600, reads.get());
            assertEquals(8, budget.reservedBytes());
            service.nextTick();
            assertTrue(service.survey(OWNER, WORLD, source, destination, ignored -> true, axis, 600, 600, reader, air::equals)
                    .isErrAnd(new SampleCaptureService.InspectionRejected(StraightSamplePlan.InspectionError.INVALID_START)::equals));
            assertEquals(600, reads.get());
            service.nextTick();
            assertTrue(service.survey(OWNER, WORLD, source, destination, ignored -> true, axis, 1, 0, (x, y, z) -> {
                access.refresh(siteId, targetZone.revision()).unwrapOrElse(error -> { throw new AssertionError(error); });
                return some(air);
            }, air::equals).isErrAnd(SampleCaptureService.PreviewAdmission.DESTINATION_CHANGED::equals));
            service.nextTick();
            var updated = access.inspect(siteId).unwrapOrElse(() -> { throw new AssertionError(); });
            assertTrue(service.survey(OWNER, WORLD, source, target(updated), ignored -> true, axis, 1, 0, (x, y, z) -> {
                access.refresh(ID, original.revision()).unwrapOrElse(error -> { throw new AssertionError(error); });
                return some(air);
            }, air::equals).isErrAnd(SampleCaptureService.PreviewAdmission.SOURCE_CHANGED::equals));
            assertEquals(8, budget.reservedBytes());
            assertEquals(1, budget.snapshot().activeReservations());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void refusesSourceOrDestinationChangedBeforeFirstSurveyRead() throws IOException {
        var siteId = new UUID(0, 2);
        var site = new Cuboid(new BlockPoint(10, 0, 0), new BlockPoint(11, 0, 0));
        var worldBounds = new Cuboid(BOUNDS.min(), site.max());
        var budget = new MemoryBudget(16);
        var axis = SampleRepeat.Axis.X;
        try (var zones = WorldZoneSession.open(directory.resolve("before-read.lrzn"), Map.of(WORLD, worldBounds),
                    Map.of(ROAD, new ZoneType(ROAD, false)), 4, 2);
                var service = open(directory.resolve("before-read.lrkr"), zones, budget)) {
            var access = zones.access(OWNER, WORLD);
            var original = access.create(ID, ROAD, BOUNDS)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var targetZone = access.create(siteId, ROAD, site)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            capture(service, access, original);
            var reads = new java.util.concurrent.atomic.AtomicInteger();
            io.github.f000nkkk.livingrealms.core.knowledge.BlockSample.Reader reader = (x, y, z) -> {
                reads.incrementAndGet();
                return some(STONE);
            };
            assertTrue(service.survey(OWNER, WORLD, target(original), target(targetZone), zone -> {
                if (zone.equals(targetZone)) {
                    access.refresh(siteId, targetZone.revision())
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                }
                return true;
            }, axis, 2, 0, reader, ignored -> false)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.DESTINATION_CHANGED::equals));
            assertEquals(0, reads.get());
            assertEquals(8, budget.reservedBytes());
            assertEquals(1, budget.snapshot().activeReservations());
            service.nextTick();
            var updated = access.inspect(siteId).unwrapOrElse(() -> { throw new AssertionError(); });
            var refreshed = new java.util.concurrent.atomic.AtomicBoolean();
            assertTrue(service.survey(OWNER, WORLD, target(original), target(updated), zone -> {
                if (zone.equals(updated) && refreshed.compareAndSet(false, true)) {
                    access.refresh(ID, original.revision())
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                }
                return true;
            }, axis, 2, 0, reader, ignored -> false)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.SOURCE_CHANGED::equals));
            assertTrue(refreshed.get());
            assertEquals(0, reads.get());
            assertEquals(8, budget.reservedBytes());
            assertEquals(1, budget.snapshot().activeReservations());
        }
        assertEquals(0, budget.reservedBytes());
        assertEquals(0, budget.snapshot().activeReservations());
    }

    @Test
    void retainedSurveyAdvancesAcrossTicksAndReleasesMotifOnCompletionCancellationAndShutdown() throws IOException {
        var siteId = new UUID(0, 2);
        var site = new Cuboid(new BlockPoint(10, 0, 0), new BlockPoint(609, 0, 0));
        var worldBounds = new Cuboid(BOUNDS.min(), site.max());
        var budget = new MemoryBudget(1212);
        var axis = SampleRepeat.Axis.X;
        var stranger = new UUID(0, 99);
        try (var zones = WorldZoneSession.open(directory.resolve("retained.lrzn"), Map.of(WORLD, worldBounds),
                    Map.of(ROAD, new ZoneType(ROAD, false)), 4, 600);
                var service = open(directory.resolve("retained.lrkr"), zones, budget)) {
            var access = zones.access(OWNER, WORLD);
            var original = access.create(ID, ROAD, BOUNDS).unwrapOrElse(error -> { throw new AssertionError(error); });
            var targetZone = access.create(siteId, ROAD, site).unwrapOrElse(error -> { throw new AssertionError(error); });
            var source = target(original);
            var destination = target(targetZone);
            capture(service, access, original);
            var reads = new java.util.concurrent.atomic.AtomicInteger();
            io.github.f000nkkk.livingrealms.core.knowledge.BlockSample.Reader reader = (x, y, z) -> {
                assertEquals(10 + reads.getAndIncrement(), x);
                return some(STONE);
            };
            assertTrue(service.advanceSurvey(OWNER, WORLD, ignored -> true, reader, ignored -> false)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.SURVEY_UNAVAILABLE::equals));
            assertFalse(service.cancelSurvey(OWNER, WORLD));
            assertTrue(service.beginSurvey(OWNER, WORLD, source, destination, ignored -> true, axis, 601)
                    .isErrAnd(new SampleCaptureService.PlanRejected(StraightSamplePlan.Error.OUTSIDE_BOUNDS)::equals));
            assertEquals(8, budget.reservedBytes());
            service.nextTick();
            var initial = service.beginSurvey(OWNER, WORLD, source, destination, ignored -> true, axis, 600)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(new SampleCaptureService.Survey(600,
                    new StraightSamplePlan.Inspection(0, 0, 0, 0, 0, 0, 0)), initial);
            assertEquals(612, budget.reservedBytes());
            assertEquals(3, budget.snapshot().activeReservations());
            assertTrue(service.beginSurvey(OWNER, WORLD, source, destination, ignored -> true, axis, 600)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.SURVEY_BUSY::equals));
            assertTrue(service.advanceSurvey(stranger, WORLD, ignored -> true, reader, ignored -> false)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.SURVEY_UNAVAILABLE::equals));
            assertTrue(service.advanceSurvey(OWNER, ROAD, ignored -> true, reader, ignored -> false)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.SURVEY_UNAVAILABLE::equals));
            assertFalse(service.cancelSurvey(stranger, WORLD));
            assertFalse(service.cancelSurvey(OWNER, ROAD));
            assertTrue(service.advanceSurvey(OWNER, WORLD, ignored -> true, reader, ignored -> false)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.TICK_CAPACITY::equals));
            assertEquals(0, reads.get());
            service.nextTick();
            var first = service.advanceSurvey(OWNER, WORLD, ignored -> true, reader, ignored -> false)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(new SampleCaptureService.Survey(600,
                    new StraightSamplePlan.Inspection(0, 512, 512, 0, 0, 0, 0)), first);
            assertEquals(612, budget.reservedBytes());
            assertTrue(service.advanceSurvey(OWNER, WORLD, ignored -> true, reader, ignored -> false)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.TICK_CAPACITY::equals));
            service.nextTick();
            var last = service.advanceSurvey(OWNER, WORLD, ignored -> true, reader, ignored -> false)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(new SampleCaptureService.Survey(600,
                    new StraightSamplePlan.Inspection(0, 600, 600, 0, 0, 0, 0)), last);
            assertEquals(600, reads.get());
            assertEquals(608, budget.reservedBytes());
            assertEquals(2, budget.snapshot().activeReservations());
            assertEquals(some(StraightSamplePlan.Observation.MATCHING),
                    service.completedCell(OWNER, WORLD, source, ignored -> true, 599)
                            .unwrapOrElse(error -> { throw new AssertionError(error); }));
            service.nextTick();
            assertTrue(service.beginSurvey(OWNER, WORLD, source, destination, ignored -> true, axis, 600).isOk());
            assertTrue(service.cancelSurvey(OWNER, WORLD));
            assertEquals(8, budget.reservedBytes());
            service.nextTick();
            assertTrue(service.beginSurvey(OWNER, WORLD, source, destination, ignored -> true, axis, 600).isOk());
            service.close();
            assertEquals(0, budget.reservedBytes());
        }
        assertEquals(0, budget.snapshot().activeReservations());
    }

    @Test
    void retainedSurveyRetiresOnStaleSourceAndCallbackFault() throws IOException {
        var budget = new MemoryBudget(16);
        var axis = SampleRepeat.Axis.X;
        var stateError = io.github.f000nkkk.livingrealms.core.knowledge.PlanInspectionSession.Error.COMPLETE;
        assertEquals(stateError, new SampleCaptureService.SurveyStateRejected(stateError).cause());
        try (var zones = zones(); var service = open(directory.resolve("retire.lrkr"), zones, budget)) {
            var access = zones.access(OWNER, WORLD);
            var original = access.create(ID, ROAD, BOUNDS).unwrapOrElse(error -> { throw new AssertionError(error); });
            var source = target(original);
            capture(service, access, original);
            assertTrue(service.beginSurvey(OWNER, WORLD, source, source, ignored -> true, axis, 2).isOk());
            service.nextTick();
            assertThrows(IllegalStateException.class, () -> service.advanceSurvey(OWNER, WORLD, ignored -> true,
                    (x, y, z) -> { throw new IllegalStateException("fixture"); }, ignored -> false));
            assertEquals(8, budget.reservedBytes());
            assertFalse(service.cancelSurvey(OWNER, WORLD));
            service.nextTick();
            assertTrue(service.beginSurvey(OWNER, WORLD, source, source, ignored -> true, axis, 2).isOk());
            access.refresh(ID, original.revision()).unwrapOrElse(error -> { throw new AssertionError(error); });
            service.nextTick();
            assertTrue(service.advanceSurvey(OWNER, WORLD, ignored -> true,
                    (x, y, z) -> { throw new AssertionError("Unexpected read"); }, ignored -> false)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.SOURCE_CHANGED::equals));
            assertEquals(8, budget.reservedBytes());
            assertFalse(service.cancelSurvey(OWNER, WORLD));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void completedSurveyRetainsOnlyBoundedMetadataAndRevalidatesBothZones() throws IOException {
        var siteId = new UUID(0, 2);
        var site = new Cuboid(new BlockPoint(10, 0, 0), new BlockPoint(12, 0, 0));
        var worldBounds = new Cuboid(BOUNDS.min(), site.max());
        var budget = new MemoryBudget(16);
        var axis = SampleRepeat.Axis.X;
        var unavailable = SampleCaptureService.PreviewAdmission.SURVEY_UNAVAILABLE;
        try (var zones = WorldZoneSession.open(directory.resolve("completed.lrzn"), Map.of(WORLD, worldBounds),
                    Map.of(ROAD, new ZoneType(ROAD, false)), 4, 3);
                var service = open(directory.resolve("completed.lrkr"), zones, budget)) {
            var access = zones.access(OWNER, WORLD);
            var original = access.create(ID, ROAD, BOUNDS).unwrapOrElse(error -> { throw new AssertionError(error); });
            var targetZone = access.create(siteId, ROAD, site).unwrapOrElse(error -> { throw new AssertionError(error); });
            var source = target(original);
            var destination = target(targetZone);
            capture(service, access, original);
            assertTrue(service.completedSurvey(OWNER, WORLD, source, ignored -> true).isErrAnd(unavailable::equals));
            assertTrue(service.beginSurvey(OWNER, WORLD, source, destination, ignored -> true, axis, 2).isOk());
            assertTrue(service.completedSurvey(OWNER, WORLD, source, ignored -> true).isErrAnd(unavailable::equals));
            service.nextTick();
            var observation = service.advanceSurvey(OWNER, WORLD, ignored -> true,
                    (x, y, z) -> x == 10 ? some(STONE) : none(), ignored -> false)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var completed = service.completedSurvey(OWNER, WORLD, source, ignored -> true)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(original, completed.source());
            assertEquals(targetZone, completed.destination());
            assertEquals(new Cuboid(site.min(), new BlockPoint(11, 0, 0)), completed.bounds());
            assertEquals(axis, completed.axis());
            assertEquals(2, completed.length());
            assertEquals(new SampleCaptureService.Survey(2,
                    new StraightSamplePlan.Inspection(0, 2, 1, 0, 0, 0, 1)), completed.survey());
            assertEquals(observation, completed.survey());
            assertEquals(StraightSamplePlan.Markers.EMPTY, completed.markers());
            var surveyId = service.completedPublication(OWNER, WORLD, source, ignored -> true)
                    .ok().toOptional().orElseThrow().surveyId();
            assertTrue(service.completedPlacementCounts(OWNER, WORLD, source, ignored -> true, surveyId)
                    .isErrAnd(error -> error instanceof SampleCaptureService.PreviewMemory));
            assertTrue(service.completedSurvey(OWNER, WORLD, source, ignored -> true).isOkAnd(completed::equals));
            assertEquals(10, budget.reservedBytes());
            assertEquals(2, budget.snapshot().activeReservations());
            assertEquals(some(StraightSamplePlan.Observation.MATCHING),
                    service.completedCell(OWNER, WORLD, source, ignored -> true, 0)
                            .unwrapOrElse(error -> { throw new AssertionError(error); }));
            assertEquals(some(StraightSamplePlan.Observation.UNAVAILABLE),
                    service.completedCell(OWNER, WORLD, source, ignored -> true, 1)
                            .unwrapOrElse(error -> { throw new AssertionError(error); }));
            assertTrue(service.completedCell(OWNER, WORLD, source, ignored -> true, -1)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.INVALID_CELL::equals));
            assertTrue(service.completedCell(OWNER, WORLD, source, ignored -> true, 2)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.INVALID_CELL::equals));
            assertTrue(service.completedCell(new UUID(0, 99), WORLD, source, ignored -> true, 0)
                    .isErrAnd(unavailable::equals));
            assertTrue(service.completedSurvey(new UUID(0, 99), WORLD, source, ignored -> true).isErrAnd(unavailable::equals));
            assertTrue(service.completedSurvey(OWNER, ROAD, source, ignored -> true).isErrAnd(unavailable::equals));
            assertTrue(service.completedSurvey(OWNER, WORLD, destination, ignored -> true).isErrAnd(unavailable::equals));
            assertTrue(service.completedSurvey(OWNER, WORLD, source, ignored -> true).isOkAnd(completed::equals));
            var changed = access.refresh(siteId, targetZone.revision()).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertTrue(service.completedSurvey(OWNER, WORLD, source, ignored -> true)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.DESTINATION_CHANGED::equals));
            assertTrue(service.completedSurvey(OWNER, WORLD, source, ignored -> true).isErrAnd(unavailable::equals));
            service.nextTick();
            assertTrue(service.beginSurvey(OWNER, WORLD, source, target(changed), ignored -> true, axis, 2).isOk());
            service.nextTick();
            assertTrue(service.advanceSurvey(OWNER, WORLD, ignored -> true, (x, y, z) -> some(STONE), ignored -> false).isOk());
            access.refresh(ID, original.revision()).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertTrue(service.completedSurvey(OWNER, WORLD, source, ignored -> true)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.SOURCE_CHANGED::equals));
            assertTrue(service.completedSurvey(OWNER, WORLD, source, ignored -> true).isErrAnd(unavailable::equals));
            assertEquals(8, budget.reservedBytes());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void completedSurveyKeepsFirstPlacementAndConflictAcrossBatches() throws IOException {
        var siteId = new UUID(0, 2);
        var site = new Cuboid(new BlockPoint(10, 0, 0), new BlockPoint(609, 0, 0));
        var worldBounds = new Cuboid(BOUNDS.min(), site.max());
        var budget = new MemoryBudget(616);
        var air = new SampleBlockState(new NamespacedId("minecraft", "air"), Map.of());
        var conflict = new SampleBlockState(new NamespacedId("test", "other"), Map.of());
        try (var zones = WorldZoneSession.open(directory.resolve("markers.lrzn"), Map.of(WORLD, worldBounds),
                    Map.of(ROAD, new ZoneType(ROAD, false)), 4, 600);
                var service = open(directory.resolve("markers.lrkr"), zones, budget)) {
            var access = zones.access(OWNER, WORLD);
            var original = access.create(ID, ROAD, BOUNDS).unwrapOrElse(error -> { throw new AssertionError(error); });
            var targetZone = access.create(siteId, ROAD, site).unwrapOrElse(error -> { throw new AssertionError(error); });
            var source = target(original);
            capture(service, access, original);
            assertTrue(service.beginSurvey(OWNER, WORLD, source, target(targetZone), ignored -> true,
                    SampleRepeat.Axis.X, 600).isOk());
            service.nextTick();
            assertTrue(service.advanceSurvey(OWNER, WORLD, ignored -> true,
                    (x, y, z) -> x < 12 ? some(air) : some(STONE), air::equals).isOk());
            service.nextTick();
            assertTrue(service.advanceSurvey(OWNER, WORLD, ignored -> true,
                    (x, y, z) -> x == 522 ? some(air) : some(conflict), air::equals).isOk());
            var completed = service.completedSurvey(OWNER, WORLD, source, ignored -> true)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(new StraightSamplePlan.Markers(some(new BlockPoint(10, 0, 0)),
                    some(new BlockPoint(523, 0, 0))), completed.markers());
            assertEquals(new StraightSamplePlan.Inspection(0, 600, 510, 3, 0, 87, 0),
                    completed.survey().observation());
            int limit = SampleCaptureService.SURVEY_PAGE_LIMIT;
            var first = service.completedPage(OWNER, WORLD, source, ignored -> true, none(), 0, limit)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var second = service.completedPage(OWNER, WORLD, source, ignored -> true,
                    some(first.surveyId()), first.next(), limit)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(completed, first.survey());
            var publication = service.completedPublication(OWNER, WORLD, source, ignored -> true)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(first.surveyId(), publication.surveyId());
            assertEquals(completed, publication.survey());
            var placements = service.completedPlacementCounts(OWNER, WORLD, source, ignored -> true, publication.surveyId())
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(List.of(new RepeatingSampleProfile.StateCount(STONE, 3)), placements);
            var expectedItems = List.of(new PlacementMaterialDemand.ItemCount(STONE.block(), 3));
            PlacementMaterialDemand.Resolver resolver = state -> some(new PlacementMaterialDemand.Cost(state.block(), 1));
            assertEquals(expectedItems, service.completedMaterialDemand(OWNER, WORLD, source, ignored -> true,
                    publication.surveyId(), resolver).ok().toOptional().orElseThrow());
            assertTrue(service.completedMaterialDemand(new UUID(0, 99), WORLD, source, ignored -> true,
                    publication.surveyId(), state -> fail("foreign resolver"))
                    .isErrAnd(error -> error instanceof SampleCaptureService.MaterialSurveyRejected));
            assertTrue(service.completedMaterialDemand(OWNER, WORLD, source, ignored -> true,
                    new UUID(0, 99), state -> fail("stale resolver"))
                    .isErrAnd(error -> error instanceof SampleCaptureService.MaterialSurveyRejected));
            assertTrue(service.completedMaterialDemand(OWNER, WORLD, source, ignored -> true,
                    publication.surveyId(), state -> none())
                    .isErrAnd(error -> error instanceof SampleCaptureService.MaterialResolutionRejected));
            assertThrows(NullPointerException.class, () -> service.completedMaterialDemand(OWNER, WORLD, source,
                    ignored -> true, publication.surveyId(), null));
            assertThrows(IllegalStateException.class, () -> service.completedMaterialDemand(OWNER, WORLD, source,
                    ignored -> true, publication.surveyId(), state -> {
                        service.completedPublication(OWNER, WORLD, source, ignored -> true);
                        return none();
                    }));
            assertEquals(expectedItems, service.completedMaterialDemand(OWNER, WORLD, source, ignored -> true,
                    publication.surveyId(), resolver).ok().toOptional().orElseThrow());
            var shortage = List.of(new PlacementMaterialAvailability.Line(STONE.block(), 3, 1, 2));
            assertEquals(shortage, service.completedMaterialAvailability(OWNER, WORLD, source, ignored -> true,
                    publication.surveyId(), resolver, item -> some(1)).ok().toOptional().orElseThrow());
            assertTrue(service.completedMaterialAvailability(OWNER, WORLD, source, ignored -> true,
                    publication.surveyId(), resolver, item -> none())
                    .isErrAnd(error -> error instanceof SampleCaptureService.MaterialStockRejected));
            assertTrue(service.completedMaterialAvailability(OWNER, WORLD, source, ignored -> true,
                    new UUID(0, 99), resolver, item -> fail("stale stock query"))
                    .isErrAnd(error -> error instanceof SampleCaptureService.MaterialSurveyRejected));
            assertTrue(service.completedMaterialAvailability(new UUID(0, 99), WORLD, source, ignored -> true,
                    publication.surveyId(), resolver, item -> fail("foreign stock query"))
                    .isErrAnd(error -> error instanceof SampleCaptureService.MaterialSurveyRejected));
            assertThrows(IllegalStateException.class, () -> service.completedMaterialAvailability(
                    OWNER, WORLD, source, ignored -> true, publication.surveyId(), resolver, item -> {
                        service.completedPublication(OWNER, WORLD, source, ignored -> true);
                        return some(1);
                    }));
            assertEquals(shortage, service.completedMaterialAvailability(OWNER, WORLD, source, ignored -> true,
                    publication.surveyId(), resolver, item -> some(1)).ok().toOptional().orElseThrow());
            assertThrows(UnsupportedOperationException.class, placements::clear);
            assertTrue(service.completedPlacementCounts(OWNER, WORLD, source, ignored -> true, new UUID(0, 99))
                    .isErrAnd(SampleCaptureService.PreviewAdmission.SURVEY_UNAVAILABLE::equals));
            assertTrue(service.completedPlacementCounts(new UUID(0, 99), WORLD, source, ignored -> true, publication.surveyId())
                    .isErrAnd(SampleCaptureService.PreviewAdmission.SURVEY_UNAVAILABLE::equals));
            assertThrows(NullPointerException.class, () -> service.completedPlacementCounts(OWNER, WORLD, source, ignored -> true, null));
            assertTrue(service.completedPublication(new UUID(0, 99), WORLD, source, ignored -> true)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.SURVEY_UNAVAILABLE::equals));
            var wire = SurveyPageCodec.Page.from(first);
            assertEquals(first.surveyId(), wire.surveyId());
            assertEquals(600, wire.total());
            assertEquals(first.start(), wire.start());
            assertEquals(first.observations(), wire.observations());
            var encoded = SurveyPageCodec.encode(wire).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(wire, SurveyPageCodec.decode(encoded).unwrapOrElse(error -> { throw new AssertionError(error); }));
            var session = new UUID(0, 123);
            var delivery = SurveyPageDelivery.from(session, first);
            assertEquals(session, delivery.scope().session());
            assertEquals(WORLD, delivery.scope().dimension());
            assertEquals(completed.source().id(), delivery.scope().source());
            assertEquals(completed.source().revision(), delivery.scope().sourceRevision());
            assertEquals(completed.destination().id(), delivery.scope().destination());
            assertEquals(completed.destination().revision(), delivery.scope().destinationRevision());
            assertEquals(completed.bounds(), delivery.scope().bounds());
            assertEquals(completed.axis(), delivery.scope().axis());
            assertEquals(wire, delivery.page());
            var packet = SurveyPageDeliveryCodec.encode(delivery).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(delivery, SurveyPageDeliveryCodec.decode(packet).unwrapOrElse(error -> { throw new AssertionError(error); }));
            assertEquals(first.surveyId(), second.surveyId());
            assertEquals(0, first.start());
            assertEquals(512, first.next());
            assertEquals(512, second.start());
            assertEquals(600, second.next());
            assertEquals(512, first.observations().size());
            assertEquals(88, second.observations().size());
            assertEquals(List.of(StraightSamplePlan.Observation.PLACEMENT, StraightSamplePlan.Observation.PLACEMENT,
                    StraightSamplePlan.Observation.MATCHING), first.observations().subList(0, 3));
            assertEquals(StraightSamplePlan.Observation.PLACEMENT, second.observations().getFirst());
            assertEquals(StraightSamplePlan.Observation.OTHER_MISMATCH, second.observations().getLast());
            assertThrows(UnsupportedOperationException.class, () -> first.observations().clear());
            var invalid = SampleCaptureService.PreviewAdmission.INVALID_CELL;
            assertTrue(service.completedPage(OWNER, WORLD, source, ignored -> true, none(), -1, limit).isErrAnd(invalid::equals));
            assertTrue(service.completedPage(OWNER, WORLD, source, ignored -> true, none(), 600, limit).isErrAnd(invalid::equals));
            assertTrue(service.completedPage(OWNER, WORLD, source, ignored -> true, none(), 0, 0).isErrAnd(invalid::equals));
            assertTrue(service.completedPage(OWNER, WORLD, source, ignored -> true, none(), 0, limit + 1).isErrAnd(invalid::equals));
            assertTrue(service.completedPage(new UUID(0, 99), WORLD, source, ignored -> true, none(), 0, limit)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.SURVEY_UNAVAILABLE::equals));
            assertEquals(608, budget.reservedBytes());
            assertEquals(2, budget.snapshot().activeReservations());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void replacementMapAdmissionFailurePreservesCompletedObservationAndReleasesNewMotif() throws IOException {
        var siteId = new UUID(0, 2);
        var site = new Cuboid(new BlockPoint(10, 0, 0), new BlockPoint(14, 0, 0));
        var worldBounds = new Cuboid(BOUNDS.min(), site.max());
        var budget = new MemoryBudget(18);
        var axis = SampleRepeat.Axis.X;
        try (var zones = WorldZoneSession.open(directory.resolve("map-replacement.lrzn"), Map.of(WORLD, worldBounds),
                    Map.of(ROAD, new ZoneType(ROAD, false)), 4, 5);
                var service = open(directory.resolve("map-replacement.lrkr"), zones, budget)) {
            var access = zones.access(OWNER, WORLD);
            var original = access.create(ID, ROAD, BOUNDS).unwrapOrElse(error -> { throw new AssertionError(error); });
            var targetZone = access.create(siteId, ROAD, site).unwrapOrElse(error -> { throw new AssertionError(error); });
            var source = target(original);
            var destination = target(targetZone);
            capture(service, access, original);
            assertTrue(service.beginSurvey(OWNER, WORLD, source, destination, ignored -> true, axis, 2).isOk());
            service.nextTick();
            assertTrue(service.advanceSurvey(OWNER, WORLD, ignored -> true, (x, y, z) -> none(), ignored -> false).isOk());
            assertEquals(10, budget.reservedBytes());
            service.nextTick();
            var previous = service.completedPage(OWNER, WORLD, source, ignored -> true, none(), 0, 1)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertTrue(service.beginSurvey(OWNER, WORLD, source, destination, ignored -> true, axis, 5)
                    .isErrAnd(error -> error instanceof SampleCaptureService.PreviewMemory));
            assertTrue(service.completedPage(OWNER, WORLD, source, ignored -> true, some(previous.surveyId()), 1, 1).isOk());
            assertEquals(10, budget.reservedBytes());
            assertEquals(2, budget.snapshot().activeReservations());
            assertEquals(some(StraightSamplePlan.Observation.UNAVAILABLE),
                    service.completedCell(OWNER, WORLD, source, ignored -> true, 1)
                            .unwrapOrElse(error -> { throw new AssertionError(error); }));
            service.nextTick();
            assertTrue(service.beginSurvey(OWNER, WORLD, source, destination, ignored -> true, axis, 2).isOk());
            assertEquals(14, budget.reservedBytes());
            assertTrue(service.completedCell(OWNER, WORLD, source, ignored -> true, 0)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.SURVEY_UNAVAILABLE::equals));
            service.nextTick();
            assertTrue(service.advanceSurvey(OWNER, WORLD, ignored -> true, (x, y, z) -> some(STONE), ignored -> false).isOk());
            assertTrue(service.completedPage(OWNER, WORLD, source, ignored -> true, some(previous.surveyId()), 1, 1)
                    .isErrAnd(SampleCaptureService.PreviewAdmission.SURVEY_UNAVAILABLE::equals));
            var replacement = service.completedPage(OWNER, WORLD, source, ignored -> true, none(), 0, 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertNotEquals(previous.surveyId(), replacement.surveyId());
            assertEquals(List.of(StraightSamplePlan.Observation.UNAVAILABLE), previous.observations());
            assertEquals(List.of(StraightSamplePlan.Observation.MATCHING, StraightSamplePlan.Observation.MATCHING),
                    replacement.observations());
            assertEquals(10, budget.reservedBytes());
        }
        assertEquals(0, budget.reservedBytes());
        assertEquals(0, budget.snapshot().activeReservations());
    }
}
