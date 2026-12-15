package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.KnowledgeArchiveCodec;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleBlockState;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneType;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenArchiveFile;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPartitionPool;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpatialPool;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpatialArchive;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.MarkerRemoval;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class WorldCheckpointTest {

    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId TYPE = new NamespacedId("test", "road");
    private static final UUID OWNER = new UUID(0, 1);
    private static final UUID ID = new UUID(0, 2);
    private static final Cuboid BOUNDS = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(1, 0, 0));
    private static final SampleBlockState STONE = new SampleBlockState(new NamespacedId("test", "stone"), Map.of());

    @TempDir
    Path directory;

    private static WorldZoneSession zones(Path path) throws IOException {
        return WorldZoneSession.open(path, Map.of(WORLD, BOUNDS), Map.of(TYPE, new ZoneType(TYPE, false)), 4, 2);
    }

    private static SampleCaptureService knowledge(Path path, WorldZoneSession zones, MemoryBudget budget) {
        return SampleCaptureService.open(path, zones, budget, 2 * SampleArchiveCodec.MAX_BLOCKS)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static SpatialZone create(WorldZoneSession zones) {
        return zones.access(OWNER, WORLD).create(ID, TYPE, BOUNDS)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static void capture(WorldZoneSession zones, SampleCaptureService knowledge, SpatialZone zone) {
        var target = new RealmZoneTargets.Target(zone.id(), WORLD, zone.revision());
        assertTrue(knowledge.capture(zones.access(OWNER, WORLD), target, ignored -> true, (x, y, z) -> some(STONE))
                .isOkAnd(zone::equals));
    }

    @Test
    void singleFlightAcknowledgesOnlyCapturedRevisionsAndShutdownSavesLatest() throws IOException {
        var zonePath = directory.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        var budget = new MemoryBudget(16);
        var staging = new MemoryBudget(4096);
        SpatialZone latest;
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, budget)) {
            var checkpoint = new WorldCheckpoint(zones, knowledge, knowledgePath, staging);
            assertTrue(checkpoint.poll().isOk());
            assertTrue(checkpoint.request().isOk());
            assertFalse(Files.exists(zonePath));
            var original = create(zones);
            capture(zones, knowledge, original);
            assertTrue(checkpoint.request().isOk());
            // A completed but unobserved write still occupies the slot.
            assertTrue(checkpoint.request().isOk());
            latest = zones.access(OWNER, WORLD).refresh(ID, original.revision())
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            capture(zones, knowledge, latest);
            assertTrue(checkpoint.awaitPending().isOk());
            assertTrue(zones.isDirty());
            assertTrue(knowledge.isDirty());
            assertEquals(0L, staging.reservedBytes());
            try (var old = zones(zonePath); var evidence = knowledge(knowledgePath, old, new MemoryBudget(8))) {
                assertTrue(old.access(OWNER, WORLD).inspect(ID).isSomeAnd(original::equals));
                assertFalse(evidence.isDirty());
            }
            assertTrue(checkpoint.request().isOk());
            checkpoint.finish();
            assertFalse(zones.isDirty());
            assertFalse(knowledge.isDirty());
            assertEquals(0L, staging.reservedBytes());
        }
        assertEquals(0L, budget.reservedBytes());
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, budget)) {
            assertTrue(zones.access(OWNER, WORLD).inspect(ID).isSomeAnd(latest::equals));
            assertEquals(8L, budget.reservedBytes());
        }
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, staging.snapshot().activeReservations());
    }

    @Test
    void vanillaSaveSignalsCoalesceAndCaptureLatestAfterOlderWorkerCompletes() throws IOException {
        var zonePath = directory.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        var budget = new MemoryBudget(16);
        var staging = new MemoryBudget(4096);
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, budget)) {
            var checkpoint = new WorldCheckpoint(zones, knowledge, knowledgePath, staging);
            assertTrue(checkpoint.requestLatest().isOk());
            assertFalse(Files.exists(zonePath));
            var original = create(zones);
            capture(zones, knowledge, original);
            assertTrue(checkpoint.requestLatest().isOk());
            for (int i = 0; i < 32; i++) {
                assertTrue(checkpoint.requestLatest().isOk());
            }
            var latest = zones.access(OWNER, WORLD).refresh(ID, original.revision())
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            capture(zones, knowledge, latest);
            assertTrue(checkpoint.awaitPending().isOk());
            assertTrue(zones.isDirty());
            assertTrue(knowledge.isDirty());
            assertTrue(checkpoint.awaitPending().isOk());
            assertFalse(zones.isDirty());
            assertFalse(knowledge.isDirty());
            assertEquals(0L, staging.reservedBytes());
            assertTrue(checkpoint.awaitPending().isOk());
            try (var restored = zones(zonePath);
                    var samples = knowledge(knowledgePath, restored, new MemoryBudget(8))) {
                assertTrue(restored.access(OWNER, WORLD).inspect(ID).isSomeAnd(latest::equals));
                assertFalse(samples.isDirty());
            }
            // A shutdown supersedes the deferred signal and drains exactly the old worker
            // before synchronously writing the latest state.
            var third = zones.access(OWNER, WORLD).refresh(ID, latest.revision())
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            capture(zones, knowledge, third);
            assertTrue(checkpoint.requestLatest().isOk());
            assertTrue(checkpoint.requestLatest().isOk());
            checkpoint.finish();
            assertTrue(checkpoint.awaitPending().isOk());
            assertFalse(zones.isDirty());
            assertFalse(knowledge.isDirty());
            assertEquals(0L, staging.reservedBytes());
        }
        assertEquals(0L, budget.reservedBytes());
    }

    @Test
    void failedExplicitSaveDropsOnlySignalAndLeavesDirtyStateForLaterRetry() throws IOException {
        var zonePath = directory.resolve("missing").resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        var budget = new MemoryBudget(16);
        var staging = new MemoryBudget(4096);
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, budget)) {
            var checkpoint = new WorldCheckpoint(zones, knowledge, knowledgePath, staging);
            capture(zones, knowledge, create(zones));
            assertTrue(checkpoint.requestLatest().isOk());
            assertTrue(checkpoint.requestLatest().isOk());
            assertTrue(checkpoint.awaitPending().isErrAnd(error -> error instanceof WorldCheckpoint.ZoneFailure));
            assertTrue(checkpoint.awaitPending().isOk());
            assertTrue(zones.isDirty());
            assertTrue(knowledge.isDirty());
            assertEquals(0L, staging.reservedBytes());
            Files.createDirectory(zonePath.getParent());
            assertTrue(checkpoint.requestLatest().isOk());
            assertTrue(checkpoint.awaitPending().isOk());
            assertFalse(zones.isDirty());
            assertFalse(knowledge.isDirty());
            assertEquals(0L, staging.reservedBytes());
        }
        assertEquals(0L, budget.reservedBytes());
    }

    @Test
    void failuresPreserveOrderingAndDirtyFlagsAndRetry() throws IOException {
        var zoneFolder = directory.resolve("zones");
        var knowledgeFolder = directory.resolve("knowledge");
        var zonePath = zoneFolder.resolve("zones.lrzn");
        var knowledgePath = knowledgeFolder.resolve("knowledge.lrkr");
        var budget = new MemoryBudget(16);
        var staging = new MemoryBudget(4096);
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, budget)) {
            var checkpoint = new WorldCheckpoint(zones, knowledge, knowledgePath, staging);
            capture(zones, knowledge, create(zones));
            var noZoneBudget = new WorldCheckpoint(zones, knowledge, knowledgePath, new MemoryBudget(0));
            assertTrue(noZoneBudget.request().isErrAnd(error -> error instanceof WorldCheckpoint.ZonePreparationFailure));
            var onlyZoneBudget = new MemoryBudget(WorldZoneSession.checkpointMemoryBytes(1));
            var tooSmall = new WorldCheckpoint(zones, knowledge, knowledgePath, onlyZoneBudget);
            assertTrue(tooSmall.request().isErrAnd(new WorldCheckpoint.PreparationFailure(
                    KnowledgeArchiveCodec.ArchiveError.MEMORY_CAPACITY)::equals));
            assertEquals(0L, onlyZoneBudget.reservedBytes());
            assertEquals(0L, onlyZoneBudget.snapshot().activeReservations());
            assertTrue(zones.isDirty());
            assertTrue(knowledge.isDirty());
            assertFalse(Files.exists(zonePath));
            Files.createDirectory(knowledgeFolder);
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.awaitPending().isErrAnd(error -> error instanceof WorldCheckpoint.ZoneFailure));
            assertTrue(zones.isDirty());
            assertTrue(knowledge.isDirty());
            assertFalse(Files.exists(knowledgePath));
            assertEquals(0L, staging.reservedBytes());
            Files.createDirectory(zoneFolder);
            Files.delete(knowledgeFolder);
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.awaitPending().isErrAnd(error -> error instanceof WorldCheckpoint.KnowledgeFailure));
            assertFalse(zones.isDirty());
            assertTrue(knowledge.isDirty());
            assertTrue(Files.exists(zonePath));
            assertEquals(0L, staging.reservedBytes());
            Files.createDirectory(knowledgeFolder);
            assertTrue(checkpoint.request().isOk());
            checkpoint.finish();
            assertFalse(knowledge.isDirty());
            assertTrue(Files.exists(knowledgePath));
            assertEquals(0L, staging.reservedBytes());
        }
        assertEquals(0L, budget.reservedBytes());
    }

    @Test
    void dirtyEmptyArchiveIsPersistedAndNoReservationSurvivesCompletion() throws IOException {
        var zonePath = directory.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        var staging = new MemoryBudget(WorldZoneSession.checkpointMemoryBytes(1));
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, new MemoryBudget(0))) {
            var checkpoint = new WorldCheckpoint(zones, knowledge, knowledgePath, staging);
            var original = create(zones);
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.awaitPending().isOk());
            assertEquals(WorldZoneSession.checkpointMemoryBytes(1), staging.peakBytes());
            assertEquals(0L, staging.reservedBytes());
            assertTrue(zones.access(OWNER, WORLD).remove(ID, original.revision()).isOk());
            assertTrue(checkpoint.requestLatest().isOk());
            checkpoint.finish();
            assertFalse(zones.isDirty());
            assertEquals(0L, staging.reservedBytes());
            assertEquals(0L, staging.snapshot().activeReservations());
        }
        try (var restored = zones(zonePath)) {
            assertEquals(0, restored.zoneCount());
            assertEquals(2L, restored.revision().value());
            assertFalse(restored.isDirty());
        }
    }

    @Test
    void shutdownRetriesOldFailureAndUsesSameBudgetForLatestDirtyState() throws IOException {
        var folder = directory.resolve("missing");
        var zonePath = folder.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        var staging = new MemoryBudget(WorldZoneSession.checkpointMemoryBytes(1));
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, new MemoryBudget(0))) {
            var original = create(zones);
            var checkpoint = new WorldCheckpoint(zones, knowledge, knowledgePath, staging);
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.awaitPending().isErrAnd(error -> error instanceof WorldCheckpoint.ZoneFailure));
            assertThrows(IOException.class, checkpoint::finish);
            assertTrue(zones.isDirty());
            assertEquals(0L, staging.reservedBytes());
            assertFalse(Files.exists(zonePath));
            Files.createDirectory(folder);
            var latest = zones.access(OWNER, WORLD).refresh(ID, original.revision()).ok().toOptional().orElseThrow();
            var insufficient = new WorldCheckpoint(zones, knowledge, knowledgePath,
                    new MemoryBudget(WorldZoneSession.checkpointMemoryBytes(1) - 1));
            assertThrows(IOException.class, insufficient::finish);
            assertTrue(zones.isDirty());
            assertFalse(Files.exists(zonePath));
            checkpoint.finish();
            assertFalse(zones.isDirty());
            assertEquals(0L, staging.reservedBytes());
            assertEquals(0L, staging.snapshot().activeReservations());
            assertEquals(latest.revision(), zones.revision());
            try (var restored = zones(zonePath)) {
                assertTrue(restored.access(OWNER, WORLD).inspect(ID).isSomeAnd(latest::equals));
            }
        }
    }

    @Test
    void shutdownKnowledgeAdmissionFailureDoesNotPublishUnbudgetedZones() throws IOException {
        var zonePath = directory.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        var sampleBudget = new MemoryBudget(16);
        var staging = new MemoryBudget(WorldZoneSession.checkpointMemoryBytes(1));
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, sampleBudget)) {
            capture(zones, knowledge, create(zones));
            var checkpoint = new WorldCheckpoint(zones, knowledge, knowledgePath, staging);
            assertThrows(IOException.class, checkpoint::finish);
            assertTrue(zones.isDirty());
            assertTrue(knowledge.isDirty());
            assertFalse(Files.exists(zonePath));
            assertFalse(Files.exists(knowledgePath));
            assertEquals(0L, staging.reservedBytes());
            assertEquals(0L, staging.snapshot().activeReservations());
            var retry = new WorldCheckpoint(zones, knowledge, knowledgePath, new MemoryBudget(4096));
            retry.finish();
            assertFalse(zones.isDirty());
            assertFalse(knowledge.isDirty());
        }
        assertEquals(0L, sampleBudget.reservedBytes());
    }

    @Test
    void cadenceSkipsCleanAndNonDueTicksAndReportsWorkerFailure() throws IOException {
        var zonePath = directory.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("missing").resolve("knowledge.lrkr");
        var budget = new MemoryBudget(16);
        var staging = new MemoryBudget(4096);
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, budget)) {
            var checkpoint = new WorldCheckpoint(zones, knowledge, knowledgePath, staging);
            var cadence = new ZoneAutosave(2);
            assertThrows(NullPointerException.class, () -> cadence.tick((WorldCheckpoint) null));
            assertTrue(cadence.tick(checkpoint).isOk());
            assertTrue(cadence.tick(checkpoint).isOk());
            assertFalse(Files.exists(zonePath));
            create(zones);
            assertTrue(cadence.tick(checkpoint).isOk());
            assertFalse(Files.exists(zonePath));
            assertTrue(cadence.tick(checkpoint).isOk());
            assertTrue(checkpoint.awaitPending().isOk());
            assertFalse(zones.isDirty());
            var original = zones.access(OWNER, WORLD).inspect(ID).unwrapOrElse(() -> { throw new AssertionError(); });
            capture(zones, knowledge, original);
            assertTrue(checkpoint.request().isOk());
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            // Poll via production cadence until it reports the expected I/O failure.
            var result = cadence.tick(checkpoint);
            while (result.isOk() && System.nanoTime() < deadline) {
                Thread.yield();
                result = cadence.tick(checkpoint);
            }
            assertTrue(result.isErrAnd(error -> error instanceof WorldCheckpoint.KnowledgeFailure));
            assertTrue(knowledge.isDirty());
            assertEquals(0L, staging.reservedBytes());
            Files.createDirectory(knowledgePath.getParent());
            checkpoint.finish();
            assertFalse(knowledge.isDirty());
            assertThrows(NullPointerException.class, () -> new WorldCheckpoint(null, knowledge, knowledgePath, staging));
            assertThrows(NullPointerException.class, () -> new WorldCheckpoint(zones, null, knowledgePath, staging));
            assertThrows(NullPointerException.class, () -> new WorldCheckpoint(zones, knowledge, null, staging));
            assertThrows(NullPointerException.class, () -> new WorldCheckpoint(zones, knowledge, knowledgePath, null));
        }
        assertEquals(0L, budget.reservedBytes());
    }

    private static final Cuboid SETTLEMENT_WORLD = new Cuboid(new BlockPoint(-224, -64, -224),
            new BlockPoint(223, 319, 223));
    private static final BlockPoint SETTLEMENT_CENTER = new BlockPoint(0, 64, 0);
    private static final UUID SECOND_SETTLEMENT = new UUID(0, 3);

    private static WorldSettlementSession settlements(Path path, MemoryBudget budget) throws IOException {
        return WorldSettlementSession.open(path, Map.of(WORLD, SETTLEMENT_WORLD), 2, budget);
    }

    @Test
    void settlementCheckpointChargesMetadataAndPreservesNewNameDuringSave() throws IOException {
        var path = directory.resolve("names.lrzn");
        var memory = new MemoryBudget(SettlementRegistry.memoryBytes(2));
        long required = WorldSettlementSession.checkpointMemoryBytes(1);
        assertEquals(WorldZoneSession.checkpointMemoryBytes(1) + 512, required);
        assertEquals(WorldZoneSession.checkpointMemoryBytes(0), WorldSettlementSession.checkpointMemoryBytes(0));
        var staging = new MemoryBudget(required);
        try (var zones = zones(directory.resolve("zones.lrzn"));
                var knowledge = knowledge(directory.resolve("knowledge.lrkr"), zones, new MemoryBudget(0));
                var settlements = settlements(path, memory)) {
            assertEquals(SettlementRegistry.memoryBytes(2), memory.reservedBytes());
            var capital = settlements.foundCapital(ID, OWNER, WORLD, SETTLEMENT_CENTER).ok().toOptional().orElseThrow();
            assertTrue(settlements.rename(OWNER, ID, capital.revision(),
                    io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.NameTarget.SETTLEMENT, "Old").isOk());
            var shortBudget = new MemoryBudget(required - 1);
            var rejected = new WorldCheckpoint(zones, knowledge, directory.resolve("knowledge.lrkr"),
                    shortBudget, some(settlements));
            assertTrue(rejected.request().isErrAnd(error -> error instanceof WorldCheckpoint.SettlementPreparationFailure));
            assertEquals(0, shortBudget.reservedBytes());
            assertFalse(Files.exists(path));
            var checkpoint = new WorldCheckpoint(zones, knowledge, directory.resolve("knowledge.lrkr"),
                    staging, some(settlements));
            assertTrue(checkpoint.request().isOk());
            var revision = settlements.at(WORLD, SETTLEMENT_CENTER).toOptional().orElseThrow().revision();
            assertTrue(settlements.rename(OWNER, ID, revision,
                    io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.NameTarget.SETTLEMENT, "New").isOk());
            assertTrue(checkpoint.awaitPending().isOk());
            assertEquals("Old", io.github.f000nkkk.livingrealms.core.settlement.SettlementArchiveFile.load(path)
                    .entries().getFirst().names().settlement());
            assertTrue(settlements.isDirty());
            assertEquals(required, staging.peakBytes());
            assertEquals(0, staging.reservedBytes());
            checkpoint.finish();
            assertEquals("New", io.github.f000nkkk.livingrealms.core.settlement.SettlementArchiveFile.load(path)
                    .entries().getFirst().names().settlement());
            assertFalse(settlements.isDirty());
            assertEquals(0, staging.reservedBytes());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void settlementCheckpointsShareFlightAndPreserveNewerRevision() throws IOException {
        var zonePath = directory.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        var settlementPath = directory.resolve("settlements.lrzn");
        var memory = new MemoryBudget(SettlementRegistry.memoryBytes(2));
        var staging = new MemoryBudget(4096);
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, new MemoryBudget(0));
                var settlements = settlements(settlementPath, memory)) {
            var checkpoint = new WorldCheckpoint(zones, knowledge, knowledgePath, staging, some(settlements));
            assertTrue(checkpoint.request().isOk());
            assertFalse(Files.exists(settlementPath));
            assertTrue(settlements.markerAt(WORLD, SETTLEMENT_CENTER).isNone());
            var first = settlements.foundCapital(ID, OWNER, WORLD, SETTLEMENT_CENTER).ok().toOptional().orElseThrow();
            assertEquals(first, settlements.markerAt(WORLD, SETTLEMENT_CENTER).toOptional().orElseThrow());
            assertTrue(settlements.isDirty());
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.requestLatest().isOk());
            var second = settlements.foundDependent(SECOND_SETTLEMENT, OWNER, WORLD, new BlockPoint(144, 64, 0))
                    .ok().toOptional().orElseThrow();
            assertTrue(checkpoint.awaitPending().isOk());
            assertTrue(settlements.isDirty());
            assertTrue(checkpoint.awaitPending().isOk());
            assertFalse(settlements.isDirty());
            assertEquals(0, staging.reservedBytes());
            assertFalse(Files.exists(zonePath));
            assertFalse(Files.exists(knowledgePath));
            checkpoint.finish();
            try (var restored = settlements(settlementPath, new MemoryBudget(SettlementRegistry.memoryBytes(2)))) {
                assertTrue(restored.find(ID).isSomeAnd(first::equals));
                assertTrue(restored.find(SECOND_SETTLEMENT).isSomeAnd(second::equals));
                assertTrue(restored.find(OWNER).isNone());
                assertTrue(restored.polityOf(ID).isSomeAnd(ID::equals));
                assertTrue(restored.polityOf(SECOND_SETTLEMENT).isSomeAnd(ID::equals));
                assertTrue(restored.polityOf(OWNER).isNone());
                assertTrue(restored.at(WORLD, SETTLEMENT_CENTER).isSomeAnd(first::equals));
                assertTrue(restored.at(WORLD, new BlockPoint(144, 64, 0)).isSomeAnd(second::equals));
                assertTrue(restored.markerAt(WORLD, SETTLEMENT_CENTER).isSomeAnd(first::equals));
                assertTrue(restored.markerAt(new NamespacedId("test", "other_world"), SETTLEMENT_CENTER).isNone());
                assertTrue(restored.markerAt(WORLD, new BlockPoint(144, 64, 0)).isSomeAnd(second::equals));
                assertTrue(restored.markerAt(WORLD, new BlockPoint(144, 65, 0)).isNone());
                assertTrue(restored.markerAt(WORLD, new BlockPoint(1, 64, 0)).isNone());
                var dependent = new BlockPoint(144, 64, 0);
                assertEquals(MarkerRemoval.OWNER,
                        restored.markerRemoval(WORLD, SETTLEMENT_CENTER, some(OWNER)));
                assertEquals(MarkerRemoval.DENIED,
                        restored.markerRemoval(WORLD, dependent, none()));
                assertEquals(MarkerRemoval.DENIED,
                        restored.markerRemoval(WORLD, dependent, some(ID)));
                assertTrue(restored.markerPlacementAllowed(WORLD, SETTLEMENT_CENTER, OWNER, true));
                assertFalse(restored.markerPlacementAllowed(WORLD, SETTLEMENT_CENTER, ID, true));
                assertFalse(restored.markerPlacementAllowed(WORLD, dependent, OWNER, true));
                assertTrue(restored.markerPlacementAllowed(WORLD, dependent, OWNER, false));
                var capitalView = restored.inspectMarker(WORLD, SETTLEMENT_CENTER, OWNER, true).toOptional().orElseThrow();
                assertEquals(first, capitalView.settlement());
                assertEquals(ID, capitalView.polity());
                var dependentView = restored.inspectMarker(WORLD, dependent, OWNER, false).toOptional().orElseThrow();
                assertEquals(second, dependentView.settlement());
                assertEquals(ID, dependentView.polity());
                var roster = restored.polityMembers(OWNER, ID);
                assertEquals(java.util.List.of(ID, SECOND_SETTLEMENT), roster.stream().map(member -> member.id()).toList());
                assertEquals(SETTLEMENT_CENTER, roster.getFirst().anchor());
                assertEquals(dependent, roster.getLast().anchor());
                assertTrue(restored.polityMembers(ID, ID).isEmpty());
                assertEquals(roster, restored.ownedPolityMembers(OWNER));
                assertTrue(restored.ownedPolityMembers(ID).isEmpty());
                assertEquals(io.github.f000nkkk.livingrealms.core.settlement.SettlementNames.EMPTY,
                        restored.namesFor(OWNER, ID).toOptional().orElseThrow());
                assertTrue(restored.inspectMarker(WORLD, dependent, ID, false).isNone());
                assertTrue(restored.inspectMarker(WORLD, dependent, OWNER, true).isNone());
                assertFalse(restored.isDirty());
                assertTrue(restored.rename(OWNER, ID, capitalView.settlement().revision(),
                        io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.NameTarget.POLITY, "State").isOk());
                assertTrue(restored.isDirty());
                assertEquals("State", restored.namesFor(OWNER, ID).toOptional().orElseThrow().polity());
                assertTrue(restored.rename(OWNER, ID, capitalView.settlement().revision(),
                        io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.NameTarget.POLITY, "Stale")
                        .isErrAnd(io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.NameFailure.STALE_REVISION::equals));
                assertEquals("State", restored.namesFor(OWNER, ID).toOptional().orElseThrow().polity());
            }
        }
        assertEquals(0, memory.reservedBytes());
        assertEquals(0, staging.reservedBytes());
    }

    @Test
    void settlementFailureLeavesDirtyAndAcknowledgesEarlierSuccessfulWrites() throws IOException {
        var zonePath = directory.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        var settlementPath = directory.resolve("missing").resolve("settlements.lrzn");
        var memory = new MemoryBudget(SettlementRegistry.memoryBytes(2));
        var staging = new MemoryBudget(4096);
        var sampleBudget = new MemoryBudget(16);
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, sampleBudget);
                var settlements = settlements(settlementPath, memory)) {
            var original = create(zones);
            assertTrue(settlements.found(ID, OWNER, WORLD, SETTLEMENT_CENTER).isOk());
            var tooSmall = new MemoryBudget(WorldZoneSession.checkpointMemoryBytes(1));
            var denied = new WorldCheckpoint(zones, knowledge, knowledgePath, tooSmall, some(settlements));
            assertTrue(denied.request().isErrAnd(error -> error instanceof WorldCheckpoint.SettlementPreparationFailure));
            assertEquals(0, tooSmall.reservedBytes());
            assertFalse(Files.exists(zonePath));
            capture(zones, knowledge, original);
            assertTrue(knowledge.isDirty());
            var checkpoint = new WorldCheckpoint(zones, knowledge, knowledgePath, staging, some(settlements));
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.awaitPending().isErrAnd(error -> error instanceof WorldCheckpoint.SettlementFailure));
            assertFalse(zones.isDirty());
            assertFalse(knowledge.isDirty());
            assertTrue(Files.exists(knowledgePath));
            assertTrue(settlements.isDirty());
            assertEquals(0, staging.reservedBytes());
            assertThrows(IOException.class, checkpoint::finish);
            Files.createDirectory(settlementPath.getParent());
            checkpoint.finish();
            assertFalse(settlements.isDirty());
            assertTrue(Files.exists(settlementPath));
            assertEquals(0, staging.reservedBytes());
            assertThrows(NullPointerException.class,
                    () -> new WorldCheckpoint(zones, knowledge, knowledgePath, staging, null));
            assertThrows(NullPointerException.class, () -> settlements.prepareCheckpoint(null));
        }
        assertEquals(0, memory.reservedBytes());
        assertEquals(0, sampleBudget.reservedBytes());
        assertThrows(IOException.class, () -> settlements(settlementPath, new MemoryBudget(0)));
    }

    @Test
    void earlierKnowledgeFailureReleasesSettlementPayloadWithoutWritingIt() throws IOException {
        var zonePath = directory.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("missing-knowledge").resolve("knowledge.lrkr");
        var settlementPath = directory.resolve("settlements.lrzn");
        var memory = new MemoryBudget(SettlementRegistry.memoryBytes(2));
        var samples = new MemoryBudget(16);
        var staging = new MemoryBudget(4096);
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, samples);
                var settlements = settlements(settlementPath, memory)) {
            capture(zones, knowledge, create(zones));
            assertTrue(settlements.found(ID, OWNER, WORLD, SETTLEMENT_CENTER).isOk());
            var checkpoint = new WorldCheckpoint(zones, knowledge, knowledgePath, staging, some(settlements));
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.awaitPending().isErrAnd(error -> error instanceof WorldCheckpoint.KnowledgeFailure));
            assertFalse(zones.isDirty());
            assertTrue(knowledge.isDirty());
            assertTrue(settlements.isDirty());
            assertFalse(Files.exists(settlementPath));
            assertEquals(0, staging.reservedBytes());
            assertEquals(0, staging.snapshot().activeReservations());
            Files.createDirectory(knowledgePath.getParent());
            checkpoint.finish();
            assertFalse(knowledge.isDirty());
            assertFalse(settlements.isDirty());
            assertTrue(Files.exists(settlementPath));
            assertEquals(0, staging.reservedBytes());
        }
        assertEquals(0, memory.reservedBytes());
        assertEquals(0, samples.reservedBytes());
    }

    @Test
    void citizensSaveAfterSettlementsAndRetainNewerAdmissions() throws IOException {
        var zonePath = directory.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        var settlementPath = directory.resolve("settlements.lrzn");
        var citizenPath = directory.resolve("citizens.lrsp");
        var memory = new MemoryBudget(1 << 20);
        var staging = new MemoryBudget(65536);
        var firstId = new UUID(7, 11);
        var secondId = new UUID(13, 17);
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, new MemoryBudget(0));
                var settlements = settlements(settlementPath, memory);
                var citizens = WorldSpatialCitizenSession.open(citizenPath, settlements, memory, MemoryBackend.HEAP, spatialConfiguration())) {
            var checkpoint = WorldCheckpoint.forSpatial(zones, knowledge, knowledgePath, staging, settlements, citizens, none());
            assertEquals(0, citizens.count());
            assertTrue(citizens.isDirty()); // New LRSP world publishes an empty current archive.
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.awaitPending().isOk());
            assertTrue(Files.exists(citizenPath));
            assertThrows(NullPointerException.class,
                    () -> WorldCheckpoint.forSpatial(zones, knowledge, knowledgePath, staging, null, citizens, none()));
            try (var other = settlements(directory.resolve("other.lrzn"),
                    new MemoryBudget(SettlementRegistry.memoryBytes(2)))) {
                assertThrows(IllegalArgumentException.class,
                        () -> WorldCheckpoint.forSpatial(zones, knowledge, knowledgePath, staging, other, citizens, none()));
            }
            assertThrows(NullPointerException.class,
                    () -> WorldCheckpoint.forSpatial(zones, knowledge, knowledgePath, staging, settlements, null, none()));
            assertTrue(citizens.admit(firstId, ID).isErr());
            assertTrue(settlements.found(ID, OWNER, WORLD, SETTLEMENT_CENTER).isOk());
            var first = citizens.admit(firstId, ID).ok().toOptional().orElseThrow();
            assertEquals(first, citizens.referenceFor(firstId).toOptional().orElseThrow());
            assertEquals(1, citizens.count());
            assertTrue(citizens.isDirty());
            assertTrue(checkpoint.requestLatest().isOk());
            assertTrue(citizens.admit(secondId, ID).isOk());
            assertTrue(checkpoint.requestLatest().isOk());
            assertTrue(checkpoint.awaitPending().isOk());
            assertTrue(Files.exists(settlementPath));
            assertTrue(citizens.isDirty());
            assertTrue(checkpoint.awaitPending().isOk());
            assertFalse(citizens.isDirty());
            assertEquals(2, CitizenSpatialArchive.load(citizenPath).partitions().stream().mapToInt(p -> p.citizens().size()).sum());
            assertEquals(0, staging.reservedBytes());
            assertTrue(citizens.rest(firstId).isNone());
            assertTrue(citizens.placeRest(firstId, WORLD, new CitizenPosition.Rest(new BlockPoint(80, 64, 0), 0), 8).isErr());
            assertFalse(citizens.isDirty());
            assertTrue(citizens.placeRest(firstId, WORLD, new CitizenPosition.Rest(SETTLEMENT_CENTER, 0), 8).isOk());
            assertTrue(citizens.isDirty());
            assertTrue(checkpoint.requestLatest().isOk());
            var moved = new BlockPoint(1, 64, 0);
            assertTrue(citizens.placeRest(firstId, WORLD, new CitizenPosition.Rest(moved, 0), 8).isOk());
            assertEquals(moved, citizens.rest(firstId).toOptional().orElseThrow().point());
            assertEquals(2, citizens.count());
            assertTrue(checkpoint.requestLatest().isOk());
            assertTrue(checkpoint.awaitPending().isOk());
            assertTrue(citizens.isDirty());
            assertTrue(checkpoint.awaitPending().isOk());
            assertFalse(citizens.isDirty());
            assertEquals(0, staging.reservedBytes());
            assertTrue(CitizenSpatialArchive.load(citizenPath).partitions().stream().flatMap(p -> p.citizens().stream()).anyMatch(state ->
                    state.identity().citizen().equals(firstId) && state.position().isSomeAnd(moved::equals)));
            checkpoint.finish();
        }
        assertEquals(0, memory.reservedBytes());
        try (var settlements = settlements(settlementPath, memory);
                var citizens = WorldSpatialCitizenSession.open(citizenPath, settlements, memory, MemoryBackend.NATIVE, spatialConfiguration())) {
            assertEquals(2, citizens.count());
            assertFalse(citizens.isDirty());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void citizenFailuresKeepDirtyStateAndReleaseAllReservations() throws IOException {
        var zonePath = directory.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        var settlementPath = directory.resolve("missing-settlement").resolve("settlements.lrzn");
        var citizenPath = directory.resolve("missing-citizens").resolve("citizens.lrsp");
        var memory = new MemoryBudget(1 << 20);
        var staging = new MemoryBudget(65536);
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, new MemoryBudget(0));
                var settlements = settlements(settlementPath, memory);
                var citizens = WorldSpatialCitizenSession.open(citizenPath, settlements, memory, MemoryBackend.HEAP, spatialConfiguration())) {
            assertTrue(settlements.found(ID, OWNER, WORLD, SETTLEMENT_CENTER).isOk());
            assertTrue(citizens.admit(new UUID(7, 11), ID).isOk());
            var limited = new MemoryBudget(WorldSettlementSession.checkpointMemoryBytes(1));
            var denied = WorldCheckpoint.forSpatial(zones, knowledge, knowledgePath, limited, settlements, citizens, none());
            assertTrue(denied.request().isErrAnd(error -> error instanceof WorldCheckpoint.CitizenPreparationFailure));
            assertEquals(0, limited.reservedBytes());
            assertFalse(Files.exists(settlementPath));
            var checkpoint = WorldCheckpoint.forSpatial(zones, knowledge, knowledgePath, staging, settlements, citizens, none());
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.awaitPending().isErrAnd(error -> error instanceof WorldCheckpoint.SettlementFailure));
            assertFalse(Files.exists(citizenPath));
            assertTrue(citizens.isDirty());
            assertEquals(0, staging.reservedBytes());
            Files.createDirectory(settlementPath.getParent());
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.awaitPending().isErrAnd(error -> error instanceof WorldCheckpoint.CitizenFailure));
            assertFalse(settlements.isDirty());
            assertTrue(citizens.isDirty());
            assertEquals(0, staging.reservedBytes());
            assertThrows(IOException.class, checkpoint::finish);
            Files.createDirectory(citizenPath.getParent());
            checkpoint.finish();
            assertFalse(citizens.isDirty());
            assertEquals(0, staging.reservedBytes());
            assertThrows(NullPointerException.class, () -> citizens.prepareCheckpoint(null));
            assertThrows(IOException.class, () -> WorldSpatialCitizenSession.open(citizenPath, settlements,
                    new MemoryBudget(0), MemoryBackend.HEAP, spatialConfiguration()));
            assertThrows(NullPointerException.class, () -> WorldSpatialCitizenSession.open(null, settlements, memory, MemoryBackend.HEAP, spatialConfiguration()));
            assertThrows(NullPointerException.class, () -> WorldSpatialCitizenSession.open(citizenPath, null, memory, MemoryBackend.HEAP, spatialConfiguration()));
        }
        assertEquals(0, memory.reservedBytes());
        Files.write(citizenPath, new byte[]{1, 2, 3});
        try (var settlements = settlements(settlementPath, memory)) {
            assertThrows(IOException.class, () -> WorldSpatialCitizenSession.open(citizenPath, settlements, memory, MemoryBackend.HEAP, spatialConfiguration()));
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void citizenCheckpointCaptureRollsBackOnFailureAndClosedPayloadCannotWrite() throws IOException {
        var budget = new MemoryBudget(64);
        var path = directory.resolve("citizens.lrct");
        var reservation = budget.reserve(64).ok().toOptional().orElseThrow();
        assertThrows(IllegalStateException.class, () -> WorldCitizenSession.Checkpoint.capture(path, reservation, Revision.INITIAL,
                () -> { throw new IllegalStateException("Injected capture failure"); }));
        assertEquals(0, budget.reservedBytes());
        var checkpoint = WorldCitizenSession.Checkpoint.capture(path,
                budget.reserve(64).ok().toOptional().orElseThrow(), Revision.INITIAL, () -> new io.github.f000nkkk.livingrealms.core.settlement.CitizenArchiveFile.Snapshot(java.util.List.of(), java.util.List.of(), 0));
        checkpoint.close();
        checkpoint.close();
        assertThrows(IllegalStateException.class, checkpoint::write);
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void hostSyncRunsAfterPublicationAndFailureRetainsDirtySnapshots() throws IOException {
        var zonePath = directory.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        var staging = new MemoryBudget(4096);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, new MemoryBudget(16))) {
            var checkpoint = new WorldCheckpoint(zones, knowledge, knowledgePath, staging, none(),
                    some(parent -> {
                        assertEquals(directory.toAbsolutePath().normalize(), parent);
                        assertTrue(Files.exists(zonePath));
                        assertTrue(Files.exists(knowledgePath));
                        if (calls.incrementAndGet() == 1) throw new IOException("force failed");
                        return io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync.Outcome.UNSUPPORTED;
                    }));
            assertTrue(checkpoint.request().isOk());
            assertEquals(0, calls.get());
            capture(zones, knowledge, create(zones));
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.awaitPending().isErrAnd(error -> error instanceof WorldCheckpoint.DirectoryFailure));
            assertTrue(zones.isDirty());
            assertTrue(knowledge.isDirty());
            assertEquals(0, staging.reservedBytes());
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.awaitPending().isOk());
            assertFalse(zones.isDirty());
            assertFalse(knowledge.isDirty());
            assertEquals(2, calls.get());
        }
    }

    @Test
    void hostSyncRefusesArchivesInDifferentDirectories() throws IOException {
        var zonePath = directory.resolve("other").resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, new MemoryBudget(16))) {
            assertThrows(IllegalArgumentException.class, () -> new WorldCheckpoint(zones, knowledge,
                    knowledgePath, new MemoryBudget(4096), none(),
                    some(parent -> fail("invalid directory"))));
        }
    }

    @Test
    void hostSyncCoversIndependentArchivesAndRejectsMismatchedDirectory() throws IOException {
        var zonePath = directory.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        var settlementPath = directory.resolve("settlements.lrzn");
        var citizenPath = directory.resolve("citizens.lrsp");
        var memory = new MemoryBudget(1 << 20);
        var staging = new MemoryBudget(65536);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, new MemoryBudget(16));
                var settlements = settlements(settlementPath, memory);
                var citizens = WorldSpatialCitizenSession.open(citizenPath, settlements, memory, MemoryBackend.HEAP, spatialConfiguration())) {
            var sync = some((io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync) parent -> {
                assertEquals(directory.toAbsolutePath().normalize(), parent);
                calls.incrementAndGet();
                return io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync.Outcome.FORCED;
            });
            var checkpoint = WorldCheckpoint.forSpatial(zones, knowledge, knowledgePath, staging,
                    settlements, citizens, sync);
            var zone = create(zones);
            checkpoint.finish();
            assertEquals(1, calls.get());
            capture(zones, knowledge, zone);
            checkpoint.finish();
            assertEquals(2, calls.get());
            assertTrue(settlements.found(ID, OWNER, WORLD, SETTLEMENT_CENTER).isOk());
            checkpoint.finish();
            assertEquals(3, calls.get());
            assertTrue(citizens.admit(new UUID(7, 11), ID).isOk());
            checkpoint.finish();
            assertEquals(4, calls.get());
            assertFalse(zones.isDirty());
            assertFalse(knowledge.isDirty());
            assertFalse(settlements.isDirty());
            assertFalse(citizens.isDirty());
            assertEquals(0, staging.reservedBytes());
            var other = Files.createDirectory(directory.resolve("other"));
            try (var outside = WorldSpatialCitizenSession.open(other.resolve("citizens.lrsp"),
                    settlements, new MemoryBudget(1 << 20), MemoryBackend.HEAP, spatialConfiguration())) {
                assertThrows(IllegalArgumentException.class, () -> WorldCheckpoint.forSpatial(zones, knowledge,
                        knowledgePath, staging, settlements, outside, sync));
            }
            try (var outside = settlements(other.resolve("settlements.lrzn"),
                    new MemoryBudget(SettlementRegistry.memoryBytes(2)))) {
                assertThrows(IllegalArgumentException.class, () -> new WorldCheckpoint(zones, knowledge,
                        knowledgePath, staging, some(outside), sync));
            }
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void hostSyncSkipsUnpublishedWorkAndRetainsEarlierFailureOnPartialPublication() throws IOException {
        var zonePath = directory.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        var staging = new MemoryBudget(4096);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, new MemoryBudget(16))) {
            var checkpoint = new WorldCheckpoint(zones, knowledge, knowledgePath, staging, none(),
                    some(parent -> {
                        calls.incrementAndGet();
                        throw new IOException("force failed");
                    }));
            capture(zones, knowledge, create(zones));
            // A directory occupying the archive path makes replacement fail.
            Files.createDirectory(zonePath);
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.awaitPending().isErrAnd(error -> error instanceof WorldCheckpoint.ZoneFailure));
            assertEquals(0, calls.get());
            Files.delete(zonePath);
            Files.createDirectory(knowledgePath);
            assertTrue(checkpoint.request().isOk());
            var failure = assertInstanceOf(WorldCheckpoint.DirectoryFailure.class,
                    checkpoint.awaitPending().err().toOptional().orElseThrow());
            assertTrue(failure.preceding().isErrAnd(error -> error instanceof WorldCheckpoint.KnowledgeFailure));
            assertEquals(1, calls.get());
            assertTrue(zones.isDirty());
            assertTrue(knowledge.isDirty());
            assertEquals(0, staging.reservedBytes());
        }
    }

    private static WorldSpatialCitizenSession.Configuration spatialConfiguration() {
        return new WorldSpatialCitizenSession.Configuration(8, 16, 8,
                new CitizenPartitionPool.Configuration(8, 16, 1024, 16384),
                new CitizenSpatialPool.RouteConfiguration(2, 64));
    }

    @Test
    void spatialCitizensShareCheckpointFlightAndDirectoryDurability() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var folder = Files.createDirectory(directory.resolve("spatial-" + backend));
            var zonePath = folder.resolve("zones.lrzn");
            var knowledgePath = folder.resolve("knowledge.lrkr");
            var settlementPath = folder.resolve("settlements.lrzn");
            var citizenPath = folder.resolve("citizens.lrsp");
            var memory = new MemoryBudget(1 << 20);
            var staging = new MemoryBudget(65536);
            var calls = new java.util.concurrent.atomic.AtomicInteger();
            var first = new UUID(7, 11);
            var second = new UUID(13, 17);
            try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, new MemoryBudget(16));
                 var settlements = settlements(settlementPath, memory);
                 var citizens = WorldSpatialCitizenSession.open(citizenPath, settlements, memory, backend, spatialConfiguration())) {
                capture(zones, knowledge, create(zones));
                assertTrue(settlements.found(ID, OWNER, WORLD, SETTLEMENT_CENTER).isOk());
                assertTrue(citizens.admit(first, ID).isOk());
                var checkpoint = WorldCheckpoint.forSpatial(zones, knowledge, knowledgePath, staging, settlements, citizens,
                        some(parent -> {
                            assertEquals(folder.toAbsolutePath().normalize(), parent);
                            assertTrue(Files.exists(zonePath));
                            assertTrue(Files.exists(knowledgePath));
                            assertTrue(Files.exists(settlementPath));
                            assertTrue(Files.exists(citizenPath));
                            if (calls.incrementAndGet() == 1) throw new IOException("directory force failed");
                            return DirectorySync.Outcome.FORCED;
                        }));
                assertTrue(checkpoint.requestLatest().isOk());
                assertTrue(citizens.admit(second, ID).isOk());
                assertTrue(checkpoint.requestLatest().isOk());
                assertTrue(checkpoint.awaitPending().isErrAnd(error -> error instanceof WorldCheckpoint.DirectoryFailure));
                assertTrue(zones.isDirty());
                assertTrue(knowledge.isDirty());
                assertTrue(settlements.isDirty());
                assertTrue(citizens.isDirty());
                assertEquals(0, staging.reservedBytes());
                assertEquals(1, CitizenSpatialArchive.load(citizenPath).partitions().stream()
                        .mapToInt(partition -> partition.citizens().size()).sum());
                assertTrue(checkpoint.requestLatest().isOk());
                var third = new UUID(19, 23);
                assertTrue(citizens.admit(third, ID).isOk());
                assertTrue(checkpoint.requestLatest().isOk());
                assertTrue(checkpoint.awaitPending().isOk());
                assertTrue(citizens.isDirty());
                assertTrue(checkpoint.awaitPending().isOk());
                assertFalse(citizens.isDirty());
                assertFalse(settlements.isDirty());
                assertFalse(knowledge.isDirty());
                assertFalse(zones.isDirty());
                assertEquals(3, calls.get());
                assertEquals(0, staging.reservedBytes());
                checkpoint.finish();
                assertEquals(3, calls.get());
            }
            assertEquals(0, memory.reservedBytes());
            try (var settlements = settlements(settlementPath, memory);
                 var citizens = WorldSpatialCitizenSession.open(citizenPath, settlements, memory, backend, spatialConfiguration())) {
                assertEquals(3, citizens.count());
                assertFalse(citizens.isDirty());
            }
            assertEquals(0, memory.reservedBytes());
        }
    }

    @Test
    void spatialCheckpointFailuresReleaseTicketAndPreserveOrderedPublication() throws IOException {
        var zonePath = directory.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        var settlementPath = directory.resolve("missing-settlement").resolve("settlements.lrzn");
        var citizenPath = directory.resolve("missing-citizens").resolve("citizens.lrsp");
        var memory = new MemoryBudget(1 << 20);
        var staging = new MemoryBudget(65536);
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, new MemoryBudget(0));
             var settlements = settlements(settlementPath, memory);
             var citizens = WorldSpatialCitizenSession.open(citizenPath, settlements, memory, MemoryBackend.HEAP, spatialConfiguration())) {
            assertTrue(settlements.found(ID, OWNER, WORLD, SETTLEMENT_CENTER).isOk());
            assertTrue(citizens.admit(new UUID(7, 11), ID).isOk());
            var limited = new MemoryBudget(WorldSettlementSession.checkpointMemoryBytes(1));
            var denied = WorldCheckpoint.forSpatial(zones, knowledge, knowledgePath, limited, settlements, citizens, none());
            assertTrue(denied.request().isErrAnd(error -> error instanceof WorldCheckpoint.CitizenPreparationFailure));
            assertEquals(0, limited.reservedBytes());
            try (var other = settlements(directory.resolve("other.lrzn"), memory)) {
                assertThrows(IllegalArgumentException.class, () -> WorldCheckpoint.forSpatial(
                        zones, knowledge, knowledgePath, staging, other, citizens, none()));
            }
            assertThrows(IllegalArgumentException.class, () -> WorldCheckpoint.forSpatial(
                    zones, knowledge, knowledgePath, staging, settlements, citizens, some(parent -> fail("invalid directory"))));
            var checkpoint = WorldCheckpoint.forSpatial(zones, knowledge, knowledgePath, staging, settlements, citizens, none());
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.awaitPending().isErrAnd(error -> error instanceof WorldCheckpoint.SettlementFailure));
            assertTrue(citizens.isDirty());
            assertFalse(Files.exists(citizenPath));
            assertEquals(0, staging.reservedBytes());
            Files.createDirectory(settlementPath.getParent());
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.awaitPending().isErrAnd(error -> error instanceof WorldCheckpoint.CitizenFailure));
            assertFalse(settlements.isDirty());
            assertTrue(citizens.isDirty());
            assertEquals(0, staging.reservedBytes());
            var failure = assertThrows(IOException.class, checkpoint::finish);
            assertNotNull(failure);
            assertFalse(settlements.isDirty());
            assertTrue(citizens.isDirty());
            assertFalse(Files.exists(citizenPath));
            assertEquals(0, staging.reservedBytes());
            assertEquals(0, staging.snapshot().activeReservations());
            Files.createDirectory(citizenPath.getParent());
            checkpoint.finish();
            assertFalse(citizens.isDirty());
            assertEquals(0, staging.reservedBytes());
            assertEquals(1, CitizenSpatialArchive.load(citizenPath).partitions().stream()
                    .mapToInt(partition -> partition.citizens().size()).sum());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void spatialOnlyCheckpointUsesDirectoryBarrierAndRetainsDirtyOnFailure() throws IOException {
        var zonePath = directory.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        var settlementPath = directory.resolve("settlements.lrzn");
        var citizenPath = directory.resolve("citizens.lrsp");
        var memory = new MemoryBudget(1 << 20);
        var staging = new MemoryBudget(65536);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, new MemoryBudget(0));
             var settlements = settlements(settlementPath, memory);
             var citizens = WorldSpatialCitizenSession.open(citizenPath, settlements, memory, MemoryBackend.HEAP, spatialConfiguration())) {
            assertTrue(settlements.found(ID, OWNER, WORLD, SETTLEMENT_CENTER).isOk());
            var initial = WorldCheckpoint.forSpatial(zones, knowledge, knowledgePath, staging, settlements, citizens, none());
            initial.finish();
            assertFalse(settlements.isDirty());
            assertFalse(citizens.isDirty());
            var sync = some((DirectorySync) parent -> {
                assertEquals(directory.toAbsolutePath().normalize(), parent);
                if (calls.incrementAndGet() == 1) throw new IOException("force failed");
                return DirectorySync.Outcome.FORCED;
            });
            var other = Files.createDirectory(directory.resolve("other-spatial"));
            try (var outside = WorldSpatialCitizenSession.open(other.resolve("citizens.lrsp"),
                    settlements, memory, MemoryBackend.HEAP, spatialConfiguration())) {
                assertThrows(IllegalArgumentException.class, () -> WorldCheckpoint.forSpatial(zones, knowledge,
                        knowledgePath, staging, settlements, outside, sync));
            }
            var checkpoint = WorldCheckpoint.forSpatial(zones, knowledge, knowledgePath, staging, settlements, citizens, sync);
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.awaitPending().isOk());
            assertEquals(0, calls.get());
            assertTrue(citizens.admit(new UUID(7, 11), ID).isOk());
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.awaitPending().isErrAnd(error -> error instanceof WorldCheckpoint.DirectoryFailure));
            assertTrue(citizens.isDirty());
            assertFalse(settlements.isDirty());
            assertEquals(0, staging.reservedBytes());
            checkpoint.finish();
            assertFalse(citizens.isDirty());
            assertEquals(2, calls.get());
            assertEquals(0, staging.reservedBytes());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void shutdownSettlementWriteFailureRetainsDirtyStateAndReleasesStaging() throws IOException {
        var zonePath = directory.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        var settlementPath = directory.resolve("missing").resolve("settlements.lrzn");
        var memory = new MemoryBudget(1 << 20);
        var staging = new MemoryBudget(65536);
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, new MemoryBudget(0));
             var settlements = settlements(settlementPath, memory)) {
            assertTrue(settlements.found(ID, OWNER, WORLD, SETTLEMENT_CENTER).isOk());
            var checkpoint = new WorldCheckpoint(zones, knowledge, knowledgePath, staging, some(settlements));
            assertThrows(IOException.class, checkpoint::finish);
            assertTrue(settlements.isDirty());
            assertEquals(0, staging.reservedBytes());
            assertFalse(Files.exists(settlementPath));
            Files.createDirectory(settlementPath.getParent());
            checkpoint.finish();
            assertFalse(settlements.isDirty());
            assertEquals(0, staging.reservedBytes());
            assertTrue(Files.exists(settlementPath));
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void reentrantCheckpointCannotAcknowledgeAnUnfinishedBirthPass() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var folder = Files.createDirectory(directory.resolve("birth-checkpoint-" + backend));
            var zonePath = folder.resolve("zones.lrzn");
            var knowledgePath = folder.resolve("knowledge.lrkr");
            var settlementPath = folder.resolve("settlements.lrzn");
            var citizenPath = folder.resolve("citizens.lrsp");
            var memory = new MemoryBudget(1 << 20);
            var staging = new MemoryBudget(65536);
            var samples = new MemoryBudget(16);
            UUID child;
            try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, samples);
                 var settlements = settlements(settlementPath, memory);
                 var citizens = WorldSpatialCitizenSession.open(citizenPath, settlements, memory, backend, spatialConfiguration())) {
                capture(zones, knowledge, create(zones));
                assertTrue(settlements.found(ID, OWNER, WORLD, SETTLEMENT_CENTER).isOk());
                assertTrue(citizens.ensureInitialCrew(ID).isOk());
                var mother = CitizenWorldContracts.initialIdentity(ID, 0);
                var father = CitizenWorldContracts.initialIdentity(ID, 2);
                var event = citizens.scheduleBirth(42, mother, father, true).ok().toOptional().orElseThrow();
                child = event.id();
                var checkpoint = WorldCheckpoint.forSpatial(zones, knowledge, knowledgePath, staging,
                        settlements, citizens, none());
                assertEquals(1, citizens.advanceDemography(42, event.dueDay(), 1, id -> {
                    assertEquals(ID, id);
                    assertEquals(4, citizens.count());
                    var failure = assertInstanceOf(WorldCheckpoint.CitizenFailure.class,
                            checkpoint.request().err().toOptional().orElseThrow());
                    assertEquals("Demographic pass still in progress", failure.cause().getMessage());
                    assertEquals(0, staging.reservedBytes());
                    assertEquals(0, staging.snapshot().activeReservations());
                    assertTrue(checkpoint.awaitPending().isOk());
                    assertFalse(Files.exists(zonePath));
                    assertFalse(Files.exists(knowledgePath));
                    assertFalse(Files.exists(settlementPath));
                    assertFalse(Files.exists(citizenPath));
                    return true;
                }).completed());
                assertEquals(5, citizens.count());
                assertEquals(0, citizens.pendingBirths());
                assertTrue(citizens.isDirty());
                assertTrue(settlements.isDirty());
                assertTrue(zones.isDirty());
                assertTrue(knowledge.isDirty());
                checkpoint.finish();
                assertFalse(citizens.isDirty());
                assertFalse(settlements.isDirty());
                assertFalse(zones.isDirty());
                assertFalse(knowledge.isDirty());
                assertEquals(0, staging.reservedBytes());
            }
            assertEquals(0, samples.reservedBytes());
            assertEquals(0, memory.reservedBytes());
            try (var settlements = settlements(settlementPath, memory);
                 var citizens = WorldSpatialCitizenSession.open(citizenPath, settlements, memory, backend, spatialConfiguration())) {
                assertEquals(5, citizens.count());
                assertEquals(0, citizens.pendingBirths());
                assertTrue(citizens.residentIds(ID).contains(child));
                assertFalse(citizens.isDirty());
            }
            assertEquals(0, memory.reservedBytes());
        }
    }

    @Test
    void familyObservationCheckpointRefusalReleasesEarlierStagingAndAllowsRetry() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var folder = Files.createDirectory(directory.resolve("family-checkpoint-" + backend));
            var zonePath = folder.resolve("zones.lrzn");
            var knowledgePath = folder.resolve("knowledge.lrkr");
            var settlementPath = folder.resolve("settlements.lrzn");
            var citizenPath = folder.resolve("citizens.lrsp");
            var memory = new MemoryBudget(1 << 20);
            var staging = new MemoryBudget(65536);
            var samples = new MemoryBudget(16);
            try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, samples);
                 var settlements = settlements(settlementPath, memory);
                 var citizens = WorldSpatialCitizenSession.open(citizenPath, settlements, memory, backend, spatialConfiguration())) {
                capture(zones, knowledge, create(zones));
                assertTrue(settlements.found(ID, OWNER, WORLD, SETTLEMENT_CENTER).isOk());
                assertTrue(citizens.ensureInitialCrew(ID).isOk());
                var mother = CitizenWorldContracts.initialIdentity(ID, 0);
                var father = CitizenWorldContracts.initialIdentity(ID, 2);
                var checkpoint = WorldCheckpoint.forSpatial(zones, knowledge, knowledgePath, staging,
                        settlements, citizens, none());
                var report = citizens.planFamilies(42, 4, (a, b) -> a.equals(mother) && b.equals(father), id -> {
                    var failure = assertInstanceOf(WorldCheckpoint.CitizenFailure.class,
                            checkpoint.request().err().toOptional().orElseThrow());
                    assertEquals("Family planning observation still in progress", failure.cause().getMessage());
                    assertEquals(0, staging.reservedBytes());
                    assertTrue(checkpoint.awaitPending().isOk());
                    assertFalse(Files.exists(zonePath));
                    assertFalse(Files.exists(knowledgePath));
                    assertFalse(Files.exists(settlementPath));
                    assertFalse(Files.exists(citizenPath));
                    return true;
                });
                assertEquals(1, report.scheduled());
                assertEquals(1, citizens.pendingBirths());
                checkpoint.finish();
                assertEquals(0, staging.reservedBytes());
                assertFalse(citizens.isDirty());
                assertFalse(settlements.isDirty());
                assertFalse(zones.isDirty());
                assertFalse(knowledge.isDirty());
            }
            assertEquals(0, samples.reservedBytes());
            assertEquals(0, memory.reservedBytes());
            try (var settlements = settlements(settlementPath, memory);
                 var citizens = WorldSpatialCitizenSession.open(citizenPath, settlements, memory, backend, spatialConfiguration())) {
                assertEquals(4, citizens.count());
                assertEquals(1, citizens.pendingBirths());
            }
            assertEquals(0, memory.reservedBytes());
        }
    }

    @Test
    void exceptionalWorkerCompletionReleasesSpatialTicketAndKeepsRevisionDirty() throws IOException {
        var zonePath = directory.resolve("zones.lrzn");
        var knowledgePath = directory.resolve("knowledge.lrkr");
        var settlementPath = directory.resolve("settlements.lrzn");
        var citizenPath = directory.resolve("citizens.lrsp");
        var memory = new MemoryBudget(1 << 20);
        var staging = new MemoryBudget(65536);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        try (var zones = zones(zonePath); var knowledge = knowledge(knowledgePath, zones, new MemoryBudget(0));
             var settlements = settlements(settlementPath, memory);
             var citizens = WorldSpatialCitizenSession.open(citizenPath, settlements, memory, MemoryBackend.HEAP, spatialConfiguration())) {
            assertTrue(settlements.found(ID, OWNER, WORLD, SETTLEMENT_CENTER).isOk());
            assertTrue(citizens.admit(new UUID(7, 11), ID).isOk());
            var checkpoint = WorldCheckpoint.forSpatial(zones, knowledge, knowledgePath, staging, settlements, citizens,
                    some(parent -> {
                        if (calls.incrementAndGet() == 1) throw new IllegalStateException("Unexpected sync failure");
                        return DirectorySync.Outcome.FORCED;
                    }));
            assertTrue(checkpoint.requestLatest().isOk());
            assertTrue(citizens.admit(new UUID(13, 17), ID).isOk());
            assertTrue(checkpoint.requestLatest().isOk());
            assertThrows(java.util.concurrent.CompletionException.class, checkpoint::awaitPending);
            assertEquals(0, staging.reservedBytes());
            assertTrue(citizens.isDirty());
            assertTrue(settlements.isDirty());
            assertTrue(checkpoint.awaitPending().isOk());
            assertEquals(1, calls.get());
            assertTrue(checkpoint.request().isOk());
            assertTrue(checkpoint.awaitPending().isOk());
            assertFalse(citizens.isDirty());
            assertFalse(settlements.isDirty());
            assertEquals(2, calls.get());
            assertEquals(0, staging.reservedBytes());
            assertEquals(2, CitizenSpatialArchive.load(citizenPath).partitions().stream()
                    .mapToInt(partition -> partition.citizens().size()).sum());
        }
        assertEquals(0, memory.reservedBytes());
    }
}
