package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.settlement.*;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class WorldSpatialCitizenSessionTest {
    private static final UUID HOME = new UUID(0, 1);
    private static final UUID MOTHER = new UUID(0, 2);
    private static final UUID FATHER = new UUID(0, 3);
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final BlockPoint CENTER = new BlockPoint(0, 64, 0);
    @TempDir Path directory;

    private WorldSettlementSession settlements(MemoryBudget budget) throws IOException {
        var session = WorldSettlementSession.open(directory.resolve("settlements.lrzn"),
                Map.of(WORLD, new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))),
                1, budget);
        assertTrue(session.found(HOME, MOTHER, WORLD, CENTER).isOk());
        return session;
    }

    private static WorldSpatialCitizenSession.Configuration config(int partitions) {
        return new WorldSpatialCitizenSession.Configuration(partitions, 16, 8,
                new CitizenPartitionPool.Configuration(8, 16, 1024, 16384),
                new CitizenSpatialPool.RouteConfiguration(2, 64));
    }

    @Test
    void failedDerivedCaptureReleasesTheRealReservationAndNeverPublishesPartialData() {
        var parent = new MemoryBudget(512);
        var child = parent.child(256);
        var first = child.reserve(128).ok().toOptional().orElseThrow();
        var failure = new IllegalStateException("interrupted derived capture");
        assertSame(failure, assertThrows(IllegalStateException.class, () ->
                WorldSpatialCitizenSession.captureReserved(first, () -> { throw failure; })));
        assertTrue(first.isClosed());
        assertEquals(0, parent.reservedBytes());
        assertEquals(0, child.reservedBytes());
        var second = child.reserve(128).ok().toOptional().orElseThrow();
        var fatal = new AssertionError("failed detached view");
        assertSame(fatal, assertThrows(AssertionError.class, () ->
                WorldSpatialCitizenSession.captureReserved(second, () -> { throw fatal; })));
        assertTrue(second.isClosed());
        assertEquals(0, parent.snapshot().activeReservations());
        var absent = child.reserve(128).ok().toOptional().orElseThrow();
        assertThrows(NullPointerException.class, () ->
                WorldSpatialCitizenSession.captureReserved(absent, () -> null));
        assertEquals(0, child.reservedBytes());
        try (var admitted = child.reserve(128).ok().toOptional().orElseThrow()) {
            assertEquals(List.of(HOME), WorldSpatialCitizenSession.captureReserved(admitted, () -> List.of(HOME)));
            assertFalse(admitted.isClosed());
            assertEquals(128, parent.reservedBytes());
        }
        assertEquals(0, parent.reservedBytes());
        assertEquals(0, child.snapshot().activeReservations());
    }

    @Test
    void registryInitializationTranslatesActualArenaExhaustionAndAllowsRetry() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(512);
            try (var scope = new io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(128).ok().toOptional().orElseThrow();
                var failure = assertThrows(IOException.class,
                        () -> WorldSpatialCitizenSession.initializeRegistry(arena, 100));
                assertEquals("Cannot initialize citizen partition registry", failure.getMessage());
                assertEquals(0, arena.usedBytes());
                var registry = WorldSpatialCitizenSession.initializeRegistry(arena, 2);
                assertEquals(2, registry.capacity());
                assertEquals(0, registry.size());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void liveFounderReservationsAndForeignTransportRegistryRejectWithoutMutation() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("identity-boundaries-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                var foreign = new UUID(7, 7);
                var unassigned = new UUID(8, 8);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    var event = session.scheduleBirth(42, mother, father, true).ok().toOptional().orElseThrow();
                    assertTrue(session.checkpoint());
                    assertFalse(session.founderIdentityConflict(HOME, mother));
                    assertTrue(session.founderIdentityConflict(foreign, mother));
                    assertFalse(session.founderIdentityConflict(HOME, unassigned));
                    assertTrue(session.founderIdentityConflict(HOME, event.id()));
                    assertEquals(4, session.count());
                    assertEquals(1, session.pendingBirths());
                    var detached = session.projectionBatch(0, 4).candidates().getFirst();
                    try (var other = WorldSettlementSession.open(
                            directory.resolve("foreign-registry-" + backend + ".lrzn"),
                            Map.of(WORLD, new Cuboid(new BlockPoint(-100, -64, -100),
                                    new BlockPoint(100, 319, 100))), 1, budget)) {
                        assertTrue(other.found(foreign, MOTHER, WORLD, CENTER).isOk());
                        assertTrue(WorldSpatialCitizenSession.resolveTransportCandidate(other.registry(),
                                detached.state()).isEmpty());
                        assertEquals(java.util.Optional.of(detached),
                                WorldSpatialCitizenSession.resolveTransportCandidate(settlements.registry(), detached.state()));
                    }
                    assertFalse(session.isDirty());
                    assertEquals(4, session.count());
                    assertEquals(1, session.pendingBirths());
                    assertTrue(session.referenceFor(event.id()).isNone());
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(4, session.count());
                    assertEquals(1, session.pendingBirths());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void missingWorldInitializesAndPendingMigrationSurvivesCheckpoint() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("spatial-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var west = new CitizenPosition.Rest(new BlockPoint(-1, 64, 0), 512);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(1))) {
                    assertTrue(session.isDirty());
                    assertEquals(0, session.count());
                    var first = session.admit(MOTHER, HOME).ok().toOptional().orElseThrow();
                    var placed = session.placeRest(MOTHER, WORLD, west, 8).ok().toOptional().orElseThrow();
                    assertEquals(first, placed.reference());
                    assertTrue(placed.migrationRefusal().isSome());
                    assertEquals(some(west), session.rest(MOTHER));
                    assertEquals(1, session.partitionCount());
                    assertTrue(session.checkpoint());
                    assertFalse(session.isDirty());
                    assertFalse(session.checkpoint());
                    assertTrue(CitizenSpatialArchive.load(file).partitions().getFirst().locality().isNone());
                    assertEquals(west, CitizenSpatialArchive.load(file).partitions().getFirst()
                            .citizens().getFirst().rest().toOptional().orElseThrow());
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(2))) {
                    assertFalse(session.isDirty());
                    var old = session.referenceFor(MOTHER).toOptional().orElseThrow();
                    var moved = session.synchronize(MOTHER, 8).ok().toOptional().orElseThrow();
                    assertNotEquals(old, moved);
                    assertEquals(some(west), session.rest(MOTHER));
                    assertTrue(session.isDirty());
                    assertTrue(session.checkpoint());
                    assertTrue(CitizenSpatialArchive.load(file).partitions().stream().anyMatch(p -> p.locality().isSome()));
                    session.close();
                    session.close();
                    assertThrows(IllegalStateException.class, session::count);
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void foundersAndSafeMovementSurviveSpatialReload() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("crew-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var first = CitizenWorldContracts.initialIdentity(HOME, 0);
                var second = CitizenWorldContracts.initialIdentity(HOME, 1);
                var west = new BlockPoint(-1, 64, 0);
                var east = new BlockPoint(0, 64, 0);
                var appearances = new java.util.HashMap<UUID, CitizenAppearance>();
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(4, session.ensureInitialCrew(HOME).ok().toOptional().orElseThrow());
                    assertEquals(4, session.count());
                    for (int i = 0; i < 4; i++) {
                        var id = CitizenWorldContracts.initialIdentity(HOME, i);
                        var appearance = session.appearance(id).toOptional().orElseThrow();
                        assertEquals(i < 2 ? CitizenLifeProfile.Sex.FEMALE : CitizenLifeProfile.Sex.MALE, appearance.sex());
                        assertEquals(CitizenLifeProfile.Stage.ADULT, appearance.stage());
                        appearances.put(id, appearance);
                    }
                    assertTrue(session.checkpoint());
                    assertEquals(4, session.ensureInitialCrew(HOME).ok().toOptional().orElseThrow());
                    assertFalse(session.isDirty());
                    assertTrue(session.appearance(MOTHER).isNone());
                    assertTrue(session.placeRest(first, WORLD, new CitizenPosition.Rest(west, 0), 8).isOk());
                    assertTrue(session.placeRest(second, WORLD, new CitizenPosition.Rest(east, 0), 8).isOk());
                    assertEquals(WorldSpatialCitizenSession.StepFailure.OCCUPIED,
                            session.step(first, WORLD, west, east, 8).err().toOptional().orElseThrow());
                    assertEquals(WorldSpatialCitizenSession.StepFailure.STALE_POSITION,
                            session.step(first, WORLD, east, west, 8).err().toOptional().orElseThrow());
                    assertEquals(WorldSpatialCitizenSession.StepFailure.INVALID_STEP,
                            session.step(first, WORLD, west, new BlockPoint(2, 64, 0), 8).err().toOptional().orElseThrow());
                    var south = new BlockPoint(0, 64, 1);
                    assertTrue(session.step(second, WORLD, east, south, 8).isOk());
                    var old = session.referenceFor(first).toOptional().orElseThrow();
                    var moved = session.step(first, WORLD, west, east, 8).ok().toOptional().orElseThrow();
                    assertNotEquals(old, moved.reference());
                    assertTrue(moved.migrationRefusal().isNone());
                    assertEquals(some(new CitizenPosition.Rest(east, 0)), session.rest(first));
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(4, session.count());
                    assertEquals(4, session.ensureInitialCrew(HOME).ok().toOptional().orElseThrow());
                    assertFalse(session.isDirty());
                    for (var entry : appearances.entrySet()) {
                        assertEquals(entry.getValue(), session.appearance(entry.getKey()).toOptional().orElseThrow());
                    }
                    assertEquals(some(new CitizenPosition.Rest(east, 0)), session.rest(first));
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void resourceLimitedFamiliesRetainExclusivePartnersAndCooldownAcrossReload() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("families-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                var otherFather = CitizenWorldContracts.initialIdentity(HOME, 3);
                var sufficient = new CitizenWorldContracts.ResourceObservation(true, 1000, 5);
                var unknown = new CitizenWorldContracts.ResourceObservation(false, 1000, 5);
                var noFood = new CitizenWorldContracts.ResourceObservation(true, 0, 5);
                var noBeds = new CitizenWorldContracts.ResourceObservation(true, 1000, 4);
                CitizenBirthEvent event;
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    assertEquals(Map.of(HOME, 4), session.populationBySettlement());
                    assertTrue(session.scheduleBirth(123, mother, mother, true).isErr());
                    assertTrue(session.scheduleBirth(123, father, mother, true).isErr());
                    assertTrue(session.scheduleBirth(123, mother, father, false).isErr());
                    for (var denied : List.of(unknown, noFood, noBeds)) {
                        assertEquals(0, session.simulateDay(123, 0, 4, 4, id -> denied, (a, b) -> true).pairs().scheduled());
                    }
                    int[] observations = {0};
                    var report = session.simulateDay(123, 0, 4, 4, id -> {
                        observations[0]++;
                        return sufficient;
                    }, (a, b) -> a.equals(mother) && b.equals(father));
                    assertEquals(1, report.pairs().scheduled());
                    assertEquals(1, observations[0]);
                    assertEquals(1, session.pendingBirths());
                    assertFalse(session.householdAllows(mother, otherFather));
                    assertTrue(session.householdAllows(mother, father));
                    assertTrue(session.checkpoint());
                    event = CitizenSpatialArchive.load(file).births().getFirst();
                    assertEquals(mother, event.mother());
                    assertEquals(father, event.father());
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertFalse(session.householdAllows(mother, otherFather));
                    var retry = session.simulateDay(123, event.dueDay(), 4, 0, id -> unknown, (a,b) -> true);
                    assertEquals(0, retry.births().completed());
                    assertEquals(1, session.pendingBirths());
                    var delivered = session.simulateDay(123, event.dueDay(), 4, 0, id -> sufficient, (a,b) -> true);
                    assertEquals(1, delivered.births().completed());
                    assertEquals(5, session.count());
                    assertEquals(0, session.pendingBirths());
                    assertTrue(session.appearance(event.id()).isSome());
                    assertTrue(session.checkpoint());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertFalse(session.householdAllows(mother, otherFather));
                    assertEquals(0, session.planFamilies(123, 4, (a,b) -> a.equals(mother), id -> true).scheduled());
                    session.advanceDemography(123, event.dueDay() + CitizenWorldContracts.BIRTH_COOLDOWN_DAYS, 0, id -> true);
                    assertEquals(1, session.planFamilies(123, 4, (a,b) -> a.equals(mother), id -> true).scheduled());
                    assertEquals(1, session.pendingBirths());
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void worldOwnerBirthsAndRejectsUnsupportedFilesWithoutResourceLeaks() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("births-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var mother = new CitizenPosition.State(new CitizenPopulation.Identity(MOTHER, HOME), none(),
                        some(CitizenGenetics.founder(123, MOTHER)), some(new CitizenLifeProfile(
                        CitizenLifeProfile.Sex.FEMALE, -25L * 365)), some(new CitizenLineage.Founder()));
                var father = new CitizenPosition.State(new CitizenPopulation.Identity(FATHER, HOME), none(),
                        some(CitizenGenetics.founder(123, FATHER)), some(new CitizenLifeProfile(
                        CitizenLifeProfile.Sex.MALE, -25L * 365)), some(new CitizenLineage.Founder()));
                var initial = new CitizenSpatialArchive.Snapshot(16, List.of(
                        new CitizenSpatialArchive.Partition(none(), List.of(mother)),
                        new CitizenSpatialArchive.Partition(none(), List.of(father))));
                CitizenSpatialArchive.save(file, initial);
                var event = CitizenBirthEvent.schedule(HOME, MOTHER, FATHER, 0);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(4))) {
                    assertFalse(session.isDirty());
                    assertTrue(session.schedule(event).isOk());
                    assertEquals(CitizenSpatialPool.Admission.DUPLICATE,
                            session.admit(event.id(), HOME).err().toOptional().orElseThrow());
                    assertEquals(1, session.pendingBirths());
                    assertEquals(0, session.advanceDemography(123, 280, 1, id -> false).completed());
                    assertTrue(session.checkpoint());
                    assertEquals(1, CitizenSpatialArchive.load(file).births().size());
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(4))) {
                    assertEquals(280, session.day());
                    assertEquals(1, session.advanceDemography(123, 280, 1, id -> true).completed());
                    assertEquals(3, session.count());
                    assertEquals(0, session.pendingBirths());
                    assertTrue(session.referenceFor(event.id()).isSome());
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
                var valid = Files.readAllBytes(file);
                var corrupt = valid.clone();
                java.nio.ByteBuffer.wrap(corrupt).putInt(4, 1);
                Files.write(file, corrupt);
                assertThrows(IOException.class, () ->
                        WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(4)));
                assertArrayEquals(corrupt, Files.readAllBytes(file));
                assertEquals(baseline, budget.reservedBytes());
                Files.write(file, valid);
                var denied = budget.child(0);
                assertThrows(IOException.class, () ->
                        WorldSpatialCitizenSession.open(file, settlements, denied, backend, config(4)));
                assertEquals(0, denied.reservedBytes());
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void rejectsInvalidConfigurationAndSimulationBudgets() throws IOException {
        var valid = config(4);
        for (int partitions : new int[]{0, CitizenSpatialArchive.MAX_PARTITIONS + 1}) {
            assertThrows(IllegalArgumentException.class, () -> new WorldSpatialCitizenSession.Configuration(
                    partitions, 16, 8, valid.storage(), valid.routing()));
        }
        assertThrows(IllegalArgumentException.class, () -> new WorldSpatialCitizenSession.Configuration(
                4, 0, 8, valid.storage(), valid.routing()));
        for (int births : new int[]{0, CitizenSpatialArchive.MAX_PENDING_BIRTHS + 1}) {
            assertThrows(IllegalArgumentException.class, () -> new WorldSpatialCitizenSession.Configuration(
                    4, 16, births, valid.storage(), valid.routing()));
        }
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            try (var settlements = settlements(budget);
                    var session = WorldSpatialCitizenSession.open(directory.resolve("validation-" + backend + ".lrsp"),
                            settlements, budget, backend, valid)) {
                assertTrue(session.checkpoint());
                assertEquals(new WorldSpatialCitizenSession.PairingReport(0, 0),
                        session.planFamilies(123, 0, (a, b) -> fail("No pair lookup"), id -> fail("No supply lookup")));
                assertEquals(new WorldSpatialCitizenSession.PairingReport(0, 0),
                        session.planFamilies(123, 8, (a, b) -> fail("Empty population"), id -> fail("Empty population")));
                assertThrows(IllegalArgumentException.class,
                        () -> session.planFamilies(123, -1, (a, b) -> true, id -> true));
                assertThrows(IllegalArgumentException.class,
                        () -> session.advanceDemography(123, 0, -1, id -> true));
                for (long[] values : List.of(new long[]{0, -1, 0}, new long[]{0, 0, -1}, new long[]{-1, 0, 0})) {
                    assertThrows(IllegalArgumentException.class, () -> session.simulateDay(123, values[0],
                            (int) values[1], (int) values[2], id -> fail("Invalid cycle"), (a, b) -> true));
                }
                assertEquals(0, session.advanceDemography(123, 0, 1, id -> fail("Empty queue")).completed());
                assertFalse(session.isDirty());
                assertEquals(WorldSpatialCitizenSession.CrewAdmission.UNKNOWN_SETTLEMENT,
                        session.ensureInitialCrew(new UUID(0, 99)).err().toOptional().orElseThrow());
                assertTrue(session.scheduleBirth(123, MOTHER, FATHER, true).isErr());
                assertFalse(session.householdAllows(MOTHER, MOTHER));
                assertFalse(session.isDirty());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void reservesCapacityAndRejectsDuplicateConceptionWithoutMutation() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("capacity-" + backend + ".lrsp");
            try (var settlements = settlements(budget);
                    var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(1))) {
                UUID mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                UUID father = CitizenWorldContracts.initialIdentity(HOME, 2);
                assertTrue(session.admit(mother, HOME).isOk());
                assertTrue(session.appearance(mother).isNone());
                assertTrue(session.ensureInitialCrew(HOME).isOk());
                assertTrue(session.appearance(mother).isSome());
                assertEquals(4, session.availableAdmissionSlots());
                var event = session.scheduleBirth(123, mother, father, true).ok().toOptional().orElseThrow();
                assertEquals(3, session.availableAdmissionSlots());
                assertTrue(session.checkpoint());
                assertInstanceOf(WorldSpatialCitizenSession.ConceptionQueue.class,
                        session.scheduleBirth(123, mother, father, true).err().toOptional().orElseThrow());
                assertFalse(session.isDirty());
                assertEquals(1, session.pendingBirths());
                for (int i = 0; i < 3; i++) {
                    assertTrue(session.admit(new UUID(1, i), HOME).isOk());
                }
                assertEquals(0, session.availableAdmissionSlots());
                assertTrue(session.checkpoint());
                assertTrue(session.admit(new UUID(1, 9), HOME).isErr());
                assertEquals(CitizenDemographicState.Admission.CAPACITY,
                        session.schedule(event).err().toOptional().orElseThrow());
                assertEquals(new WorldSpatialCitizenSession.PairingReport(0, 0),
                        session.planFamilies(123, 16, (a, b) -> fail("No capacity"), id -> fail("No capacity")));
                assertEquals(7, session.count());
                assertFalse(session.isDirty());
                session.advanceDemography(123, 0, 1, id -> fail("Not due"));
                assertTrue(session.isDirty());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void rejectedAdmissionRetainsAccountedViewsAndSuccessfulAdmissionRefreshesMembership() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("admission-cache-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                    var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                    var event = session.scheduleBirth(42, mother, father, true).ok().toOptional().orElseThrow();
                    assertTrue(session.checkpoint());
                    var ages = session.agePopulationBySettlement();
                    assertTrue(session.householdAllows(mother, father));
                    var projection = session.projectionBatch(0, 4);
                    long demographics = session.demographicSnapshotReservedBytes();
                    long order = session.projectionOrderReservedBytes();
                    long retained = budget.reservedBytes();
                    assertTrue(demographics > 0);
                    assertTrue(order > 0);

                    assertEquals(CitizenSpatialPool.Admission.DUPLICATE,
                            session.admit(mother, HOME).err().toOptional().orElseThrow());
                    var unknown = new UUID(9, 9);
                    var rejection = new CitizenSpatialPool.RegionRejected(CitizenRegion.Rejection.UNKNOWN_SETTLEMENT);
                    assertEquals(rejection, session.admit(MOTHER, unknown).err().toOptional().orElseThrow());
                    assertEquals(rejection, session.admit(mother, unknown).err().toOptional().orElseThrow());
                    assertEquals(CitizenSpatialPool.Admission.DUPLICATE,
                            session.admit(event.id(), unknown).err().toOptional().orElseThrow());

                    assertEquals(demographics, session.demographicSnapshotReservedBytes());
                    assertEquals(order, session.projectionOrderReservedBytes());
                    assertEquals(retained, budget.reservedBytes());
                    assertEquals(ages, session.agePopulationBySettlement());
                    assertEquals(projection, session.projectionBatch(0, 4));
                    assertTrue(session.householdAllows(mother, father));
                    assertEquals(1, session.pendingBirths());
                    assertFalse(session.isDirty());

                    assertTrue(session.admit(MOTHER, HOME).isOk());
                    assertEquals(0, session.demographicSnapshotReservedBytes());
                    assertEquals(0, session.projectionOrderReservedBytes());
                    assertEquals(Map.of(HOME, 5), session.populationBySettlement());
                    assertTrue(session.isDirty());
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(Map.of(HOME, 5), session.populationBySettlement());
                    assertEquals(1, session.pendingBirths());
                    assertTrue(session.householdAllows(CitizenWorldContracts.initialIdentity(HOME, 0), CitizenWorldContracts.initialIdentity(HOME, 2)));
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void familyPlanningStopsAfterReservingTheLastWorldSlotAndDeliverySurvivesReload() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("last-family-slot-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                CitizenBirthEvent event;
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(1))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    for (int i = 0; i < 3; i++) assertTrue(session.admit(new UUID(5, i), HOME).isOk());
                    assertEquals(1, session.availableAdmissionSlots());
                    int[] checks = {0};
                    var report = session.planFamilies(42, 16, (mother, father) -> {
                        checks[0]++;
                        return true;
                    }, id -> {
                        assertEquals(HOME, id);
                        return true;
                    });
                    assertEquals(new WorldSpatialCitizenSession.PairingReport(1, 1), report);
                    assertEquals(1, checks[0]);
                    assertEquals(7, session.count());
                    assertEquals(1, session.pendingBirths());
                    assertEquals(0, session.availableAdmissionSlots());
                    assertTrue(session.checkpoint());
                    event = CitizenSpatialArchive.load(file).births().getFirst();
                    assertEquals(new WorldSpatialCitizenSession.PairingReport(0, 0),
                            session.planFamilies(42, 16, (a, b) -> fail("Full world"), id -> fail("Full world")));
                    assertFalse(session.isDirty());
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(1))) {
                    assertEquals(0, session.availableAdmissionSlots());
                    assertEquals(1, session.advanceDemography(42, event.dueDay(), 1, id -> true).completed());
                    assertEquals(8, session.count());
                    assertEquals(0, session.pendingBirths());
                    assertEquals(0, session.availableAdmissionSlots());
                    assertTrue(session.residentIds(HOME).contains(event.id()));
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void validatesTerrainScaffoldAndRecoveryBeforeChangingPosition() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("motion-" + backend + ".lrsp");
            try (var settlements = settlements(budget);
                    var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                var origin = new CitizenPosition.Rest(CENTER, 0);
                var east = new CitizenPosition.Rest(new BlockPoint(1, 64, 0), 0);
                var high = new CitizenPosition.Rest(new BlockPoint(1, 65, 0), 0);
                var far = new CitizenPosition.Rest(new BlockPoint(90, 64, 0), 0);
                var wrongWorld = new NamespacedId("minecraft", "the_nether");
                assertTrue(session.checkpoint());
                assertEquals(CitizenPosition.Admission.NOT_CITIZEN,
                        session.placeRest(MOTHER, WORLD, origin, 8).err().toOptional().orElseThrow());
                assertEquals(WorldSpatialCitizenSession.StepFailure.UNKNOWN_CITIZEN,
                        session.stepRest(MOTHER, WORLD, origin, east, 8).err().toOptional().orElseThrow());
                assertFalse(session.isDirty());
                assertTrue(session.admit(MOTHER, HOME).isOk());
                assertTrue(session.placeRest(MOTHER, WORLD, origin, 8).isOk());
                assertTrue(session.checkpoint());
                assertThrows(IllegalArgumentException.class, () -> session.placeRest(MOTHER, WORLD, east, 0));
                assertThrows(IllegalArgumentException.class, () -> session.stepRest(MOTHER, WORLD, origin, east, 0));
                assertEquals(WorldSpatialCitizenSession.StepFailure.INVALID_STEP,
                        session.stepRest(MOTHER, WORLD, origin, high, 8).err().toOptional().orElseThrow());
                assertEquals(WorldSpatialCitizenSession.StepFailure.INVALID_STEP,
                        session.stepRest(MOTHER, WORLD, origin, far, 8).err().toOptional().orElseThrow());
                assertEquals(WorldSpatialCitizenSession.StepFailure.INVALID_STEP,
                        session.step(MOTHER, WORLD, CENTER, new BlockPoint(1, 66, 0), 8).err().toOptional().orElseThrow());
                assertEquals(WorldSpatialCitizenSession.StepFailure.INVALID_STEP,
                        session.climbScaffold(MOTHER, WORLD, origin, east, 8).err().toOptional().orElseThrow());
                assertEquals(WorldSpatialCitizenSession.StepFailure.INVALID_STEP,
                        session.recoverRest(MOTHER, WORLD, origin, origin, 8).err().toOptional().orElseThrow());
                assertEquals(WorldSpatialCitizenSession.StepFailure.INVALID_STEP,
                        session.recoverRest(MOTHER, WORLD, origin, far, 8).err().toOptional().orElseThrow());
                assertEquals(WorldSpatialCitizenSession.StepFailure.OUTSIDE_TERRITORY,
                        session.stepRest(MOTHER, wrongWorld, origin, east, 8).err().toOptional().orElseThrow());
                assertEquals(some(origin), session.rest(MOTHER));
                assertFalse(session.isDirty());
                assertTrue(session.stepRest(MOTHER, WORLD, origin, east, 8).isOk());
                assertTrue(session.climbScaffold(MOTHER, WORLD, east, high, 8).isOk());
                assertTrue(session.recoverRest(MOTHER, WORLD, high, east, 8).isOk());
                assertEquals(some(east), session.rest(MOTHER));
                assertTrue(session.checkpoint());
                assertTrue(session.synchronize(MOTHER, 8).isOk());
                assertFalse(session.isDirty());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void contradictoryPendingHouseholdsFailClosedAfterReload() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("conflicts-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                UUID first = CitizenWorldContracts.initialIdentity(HOME, 0);
                UUID second = CitizenWorldContracts.initialIdentity(HOME, 1);
                UUID father = CitizenWorldContracts.initialIdentity(HOME, 2);
                UUID other = CitizenWorldContracts.initialIdentity(HOME, 3);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    // Low-level trusted event API can represent contradictory household evidence.
                    assertTrue(session.schedule(CitizenBirthEvent.schedule(HOME, first, father, 0)).isOk());
                    assertTrue(session.schedule(CitizenBirthEvent.schedule(HOME, second, father, 0)).isOk());
                    assertTrue(session.checkpoint());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertFalse(session.householdAllows(first, father));
                    assertFalse(session.householdAllows(second, father));
                    assertFalse(session.householdAllows(first, other));
                    assertFalse(session.householdAllows(other, father));
                    assertEquals(0, session.planFamilies(123, 4, (a, b) -> true, id -> true).scheduled());
                    assertEquals(2, session.pendingBirths());
                    assertFalse(session.isDirty());
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void founderAllocationRefusalsRollbackNewRowsAndRetainExistingIdentity() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("founder-pressure-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var valid = config(4);
                var failures = new java.util.HashSet<Class<?>>();
                boolean repairedRefusal = false;
                for (int bytes = 1024; bytes <= 8192; bytes += 64) {
                    var limited = new WorldSpatialCitizenSession.Configuration(4, 16, 8,
                            new CitizenPartitionPool.Configuration(8, 16, 1024, bytes), valid.routing());
                    Files.deleteIfExists(file);
                    try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, limited)) {
                        assertTrue(session.checkpoint());
                        long retained = budget.reservedBytes();
                        var result = session.ensureInitialCrew(HOME);
                        if (result.isErr()) {
                            var refusal = result.err().toOptional().orElseThrow();
                            failures.add(refusal.getClass());
                            assertEquals(0, session.count(), "First founder must roll back at " + bytes);
                            assertEquals(0, session.partitionCount(), "Failed new store must retire at " + bytes);
                            assertFalse(session.isDirty(), "Unpublished founder must not dirty the checkpoint at " + bytes);
                            assertFalse(session.checkpoint());
                            assertEquals(retained, budget.reservedBytes(), "Failed new store must release memory at " + bytes);
                            assertTrue(CitizenSpatialArchive.load(file).partitions().isEmpty());
                            for (int i = 0; i < 4; i++) {
                                assertTrue(session.referenceFor(CitizenWorldContracts.initialIdentity(HOME, i)).isNone());
                            }
                        } else {
                            assertEquals(4, session.count());
                        }
                    }
                    assertEquals(baseline, budget.reservedBytes());
                    if (failures.contains(WorldSpatialCitizenSession.CrewGenome.class) && !repairedRefusal) {
                        try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, limited)) {
                            UUID founder = CitizenWorldContracts.initialIdentity(HOME, 0);
                            assertTrue(session.admit(founder, HOME).isOk());
                            var ref = session.referenceFor(founder);
                            assertTrue(session.ensureInitialCrew(HOME).isErr());
                            assertEquals(1, session.count());
                            assertEquals(ref, session.referenceFor(founder));
                            repairedRefusal = true;
                        }
                        assertEquals(baseline, budget.reservedBytes());
                    }
                    if (failures.containsAll(List.of(WorldSpatialCitizenSession.CrewStorage.class,
                            WorldSpatialCitizenSession.CrewGenome.class, WorldSpatialCitizenSession.CrewLife.class,
                            WorldSpatialCitizenSession.CrewLineage.class)) && repairedRefusal) break;
                }
                assertTrue(failures.containsAll(List.of(WorldSpatialCitizenSession.CrewStorage.class,
                        WorldSpatialCitizenSession.CrewGenome.class, WorldSpatialCitizenSession.CrewLife.class,
                        WorldSpatialCitizenSession.CrewLineage.class)), failures::toString);
                assertTrue(repairedRefusal);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, valid)) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    assertEquals(4, session.count());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void independentSettlementsDoNotSharePartnersOrBirthReservations() throws IOException {
        UUID other = new UUID(0, 40);
        UUID owner = new UUID(0, 41);
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("independent-" + backend + ".lrsp");
            try (var settlements = WorldSettlementSession.open(directory.resolve("independent-settlements.lrzn"),
                    Map.of(WORLD, new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(400, 319, 100))),
                    2, budget)) {
                assertTrue(settlements.found(HOME, MOTHER, WORLD, CENTER).isOk());
                assertTrue(settlements.found(other, owner, WORLD, new BlockPoint(240, 64, 0)).isOk());
                long baseline = budget.reservedBytes();
                var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                var otherMother = CitizenWorldContracts.initialIdentity(other, 0);
                var otherFather = CitizenWorldContracts.initialIdentity(other, 2);
                var supply = new CitizenWorldContracts.ResourceObservation(true, 1000, 5);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    assertTrue(session.ensureInitialCrew(other).isOk());
                    assertEquals(Map.of(HOME, 4, other, 4), session.populationBySettlement());
                    assertEquals(java.util.stream.IntStream.range(0, 4)
                            .mapToObj(index -> CitizenWorldContracts.initialIdentity(HOME, index)).sorted().toList(),
                            session.residentIds(HOME));
                    assertEquals(java.util.stream.IntStream.range(0, 4)
                            .mapToObj(index -> CitizenWorldContracts.initialIdentity(other, index)).sorted().toList(),
                            session.residentIds(other));
                    assertEquals(List.of(), session.residentIds(new UUID(999, 999)));
                    assertThrows(NullPointerException.class, () -> session.residentIds(null));
                    assertTrue(session.scheduleBirth(123, mother, otherFather, true).isErr());
                    var observations = new java.util.HashMap<UUID, Integer>();
                    var report = session.simulateDay(123, 0, 4, 16, id -> {
                        observations.merge(id, 1, Integer::sum);
                        return supply;
                    }, (a, b) -> (a.equals(mother) && b.equals(father))
                            || (a.equals(otherMother) && b.equals(otherFather)));
                    assertEquals(2, report.pairs().scheduled());
                    assertEquals(Map.of(HOME, 1, other, 1), observations);
                    assertEquals(2, session.pendingBirths());
                    var edge = new BlockPoint(79, 64, 0);
                    assertTrue(session.placeRest(mother, WORLD, new CitizenPosition.Rest(edge, 0), 8).isOk());
                    assertEquals(WorldSpatialCitizenSession.StepFailure.OUTSIDE_TERRITORY,
                            session.step(mother, WORLD, edge, new BlockPoint(80, 64, 0), 8)
                                    .err().toOptional().orElseThrow());
                    assertTrue(session.step(mother, WORLD, edge, new BlockPoint(78, 64, 0), 8).isOk());
                    var otherRest = new CitizenPosition.Rest(new BlockPoint(240, 64, 0), 512);
                    assertTrue(session.placeRest(otherMother, WORLD, otherRest, 8).isOk());
                    var local = session.positionedCitizens(HOME);
                    assertEquals(List.of(mother), local.stream().map(row -> row.identity().citizen()).toList());
                    assertTrue(local.getFirst().genome().isSome());
                    assertTrue(local.getFirst().life().isSome());
                    assertTrue(local.getFirst().lineage().isSome());
                    var remote = session.positionedCitizens(other);
                    assertEquals(List.of(otherMother), remote.stream().map(row -> row.identity().citizen()).toList());
                    assertEquals(otherRest, remote.getFirst().rest().toOptional().orElseThrow());
                    assertTrue(session.family(HOME, otherMother).isNone());
                    assertTrue(session.family(other, mother).isNone());
                    assertEquals(CitizenFamilySnapshot.Parentage.UNRECORDED,
                            session.family(other, otherFather).toOptional().orElseThrow().parentage());
                    assertTrue(session.checkpoint());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    var report = session.simulateDay(123, 280, 8, 0, id -> id.equals(HOME) ? supply :
                            new CitizenWorldContracts.ResourceObservation(false, 0, 0), (a, b) -> true);
                    assertEquals(1, report.births().completed());
                    assertEquals(Map.of(HOME, 5, other, 4), session.populationBySettlement());
                    assertEquals(1, session.pendingBirths());
                    assertEquals(1, session.simulateDay(123, 280, 8, 0, id -> supply, (a, b) -> true)
                            .births().completed());
                    assertEquals(Map.of(HOME, 5, other, 5), session.populationBySettlement());
                    assertEquals(1, session.family(HOME, mother).toOptional().orElseThrow().knownChildren());
                    assertEquals(1, session.family(other, otherMother).toOptional().orElseThrow().knownChildren());
                    assertEquals(1, session.positionedCitizens(HOME).size());
                    assertEquals(1, session.positionedCitizens(other).size());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void pairingBudgetWalksOnlyLocalCandidatesInUuidOrderAndWraps() throws IOException {
        var other = new UUID(0, 40);
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var folder = Files.createDirectory(directory.resolve("local-pairs-" + backend));
            try (var settlements = WorldSettlementSession.open(folder.resolve("settlements.lrzn"),
                    Map.of(WORLD, new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(400, 319, 100))),
                    2, budget)) {
                assertTrue(settlements.found(HOME, MOTHER, WORLD, CENTER).isOk());
                assertTrue(settlements.found(other, FATHER, WORLD, new BlockPoint(240, 64, 0)).isOk());
                var split = folder.resolve("split.lrsp");
                var founder = some((CitizenLineage) new CitizenLineage.Founder());
                CitizenSpatialArchive.save(split, new CitizenSpatialArchive.Snapshot(16,
                        List.of(new CitizenSpatialArchive.Partition(none(), List.of(
                                new CitizenPosition.State(new CitizenPopulation.Identity(MOTHER, HOME), none(),
                                        some(CitizenGenetics.founder(123, MOTHER)),
                                        some(new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, -25L * 365)), founder),
                                new CitizenPosition.State(new CitizenPopulation.Identity(FATHER, other), none(),
                                        some(CitizenGenetics.founder(123, FATHER)),
                                        some(new CitizenLifeProfile(CitizenLifeProfile.Sex.MALE, -25L * 365)), founder))))));
                try (var session = WorldSpatialCitizenSession.open(split, settlements, budget, backend, config(8))) {
                    assertEquals(new WorldSpatialCitizenSession.PairingReport(0, 0),
                            session.planFamilies(123, 32, (a, b) -> fail("Foreign pair"), id -> fail("Foreign demand")));
                }
                try (var session = WorldSpatialCitizenSession.open(folder.resolve("crews.lrsp"),
                        settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    assertTrue(session.ensureInitialCrew(other).isOk());
                    assertTrue(session.checkpoint());
                    var expected = new java.util.ArrayList<List<UUID>>();
                    for (var home : List.of(HOME, other)) {
                        for (int m = 0; m < 2; m++) {
                            for (int f = 2; f < 4; f++) {
                                expected.add(List.of(CitizenWorldContracts.initialIdentity(home, m),
                                        CitizenWorldContracts.initialIdentity(home, f)));
                            }
                        }
                    }
                    expected.sort(java.util.Comparator.<List<UUID>, UUID>comparing(pair -> pair.getFirst())
                            .thenComparing(pair -> pair.getLast()));
                    var visited = new java.util.ArrayList<List<UUID>>();
                    java.util.function.BiPredicate<UUID, UUID> reject = (mother, father) -> {
                        visited.add(List.of(mother, father));
                        return false;
                    };
                    assertEquals(new WorldSpatialCitizenSession.PairingReport(3, 0),
                            session.planFamilies(123, 3, reject, id -> fail("Rejected pair")));
                    assertEquals(expected.subList(0, 3), visited);
                    assertEquals(new WorldSpatialCitizenSession.PairingReport(5, 0),
                            session.planFamilies(123, 5, reject, id -> fail("Rejected pair")));
                    assertEquals(expected, visited);
                    visited.clear();
                    assertEquals(new WorldSpatialCitizenSession.PairingReport(8, 0),
                            session.planFamilies(123, 32, reject, id -> fail("Rejected pair")));
                    assertEquals(expected, visited);
                    assertEquals(0, session.pendingBirths());
                    assertFalse(session.isDirty());
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void familyObserversCannotMutateOrCaptureAndFailureReleasesTheGuard() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("pair-observer-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                var outsider = new UUID(9, 9);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    assertTrue(session.checkpoint());
                    var checkpointBudget = budget.child(65536);
                    var stop = new IllegalStateException("observer failed");
                    assertSame(stop, assertThrows(IllegalStateException.class, () ->
                            session.planFamilies(42, 4, (a, b) -> {
                                assertEquals(4, session.count());
                                assertTrue(session.householdAllows(a, b));
                                assertThrows(IllegalStateException.class, () -> session.admit(outsider, HOME));
                                assertThrows(IllegalStateException.class, session::close);
                                assertThrows(IOException.class, () -> session.prepareCheckpoint(checkpointBudget));
                                throw stop;
                            }, id -> fail("Household observer did not approve"))));
                    assertFalse(session.isDirty());
                    assertEquals(0, session.pendingBirths());
                    assertEquals(0, checkpointBudget.reservedBytes());

                    var report = session.simulateDay(42, 0, 0, 4, id -> {
                        assertEquals(HOME, id);
                        assertEquals(4, session.count());
                        assertThrows(IllegalStateException.class, () -> session.scheduleBirth(42, mother, father, true));
                        assertThrows(IllegalStateException.class, () -> session.advanceDemography(42, 0, 0,
                                ignored -> fail("Recursive delivery")));
                        assertThrows(IllegalStateException.class, session::checkpoint);
                        assertThrows(IOException.class, () -> session.prepareCheckpoint(checkpointBudget));
                        return new CitizenWorldContracts.ResourceObservation(true, 1000, 5);
                    }, (a, b) -> a.equals(mother) && b.equals(father));
                    assertEquals(1, report.pairs().scheduled());
                    assertEquals(1, session.pendingBirths());
                    assertEquals(4, session.count());
                    assertTrue(session.referenceFor(outsider).isNone());
                    assertEquals(0, checkpointBudget.reservedBytes());
                    assertTrue(session.checkpoint());
                    assertTrue(session.admit(outsider, HOME).isOk());
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(5, session.count());
                    assertEquals(1, session.pendingBirths());
                    assertTrue(session.householdAllows(mother, father));
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void pairingBudgetExcludesPendingMothersAndCooldownUntilEligibilityReturns() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("eligible-pairs-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                var otherMother = CitizenWorldContracts.initialIdentity(HOME, 1);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                var otherFather = CitizenWorldContracts.initialIdentity(HOME, 3);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    var event = session.scheduleBirth(42, mother, father, true).ok().toOptional().orElseThrow();
                    java.util.function.BiPredicate<UUID, UUID> rejectOther = (a, b) -> {
                        assertEquals(otherMother, a);
                        assertEquals(otherFather, b);
                        return false;
                    };
                    assertEquals(new WorldSpatialCitizenSession.PairingReport(2, 0),
                            session.planFamilies(42, 16, rejectOther, id -> fail("Rejected pair")));
                    assertEquals(1, session.advanceDemography(42, event.dueDay(), 1, id -> true).completed());
                    assertEquals(new WorldSpatialCitizenSession.PairingReport(2, 0),
                            session.planFamilies(42, 16, rejectOther, id -> fail("Rejected pair")));
                    session.advanceDemography(42, event.dueDay()
                            + CitizenWorldContracts.BIRTH_COOLDOWN_DAYS - 1, 0, id -> true);
                    assertEquals(new WorldSpatialCitizenSession.PairingReport(2, 0),
                            session.planFamilies(42, 16, rejectOther, id -> fail("Rejected pair")));
                    session.advanceDemography(42, event.dueDay()
                            + CitizenWorldContracts.BIRTH_COOLDOWN_DAYS, 0, id -> true);
                    var visited = new java.util.HashSet<UUID>();
                    assertEquals(new WorldSpatialCitizenSession.PairingReport(4, 0),
                            session.planFamilies(42, 16, (a, b) -> {
                                visited.add(a);
                                return false;
                            }, id -> fail("Rejected pair")));
                    assertEquals(java.util.Set.of(mother, otherMother), visited);
                    assertTrue(session.scheduleBirth(42, mother, father, true).isOk());
                    assertTrue(session.scheduleBirth(42, otherMother, otherFather, true).isOk());
                    assertEquals(new WorldSpatialCitizenSession.PairingReport(0, 0),
                            session.planFamilies(42, 16, (a, b) -> fail("No eligible mother"), id -> true));
                    assertEquals(2, session.pendingBirths());
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void lessonsAreBoundedByAgeTradeAndSettlementAndPersistAcrossReload() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("mentorship-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                var mentor = new UUID(3, 31);
                var learner = new UUID(3, 32);
                var elder = new UUID(3, 33);
                var child = new UUID(3, 34);
                var unprofiled = new UUID(3, 35);
                var trade = io.github.f000nkkk.livingrealms.core.settlement.CitizenSkills.Trade.BUILDER;
                var mining = io.github.f000nkkk.livingrealms.core.settlement.CitizenSkills.Trade.MINER;
                var empty = io.github.f000nkkk.livingrealms.core.settlement.CitizenSkills.EMPTY;
                var skilled = empty.gain(trade, 3000);
                var sex = CitizenLifeProfile.Sex.FEMALE;
                int adolescent = CitizenLifeProfile.ADOLESCENT_AGE_DAYS;
                var teacher = new CitizenPosition.State(new CitizenPopulation.Identity(mentor, HOME), none(),
                        none(), some(new CitizenLifeProfile(sex, -25L * 365)), none(), 0, some(skilled));
                var retired = new CitizenPosition.State(new CitizenPopulation.Identity(elder, HOME), none(),
                        none(), some(new CitizenLifeProfile(sex, -70L * 365)), none(), 0, some(skilled));
                var student = new CitizenPosition.State(new CitizenPopulation.Identity(learner, HOME), none(),
                        none(), some(new CitizenLifeProfile(sex, -adolescent)));
                var younger = new CitizenPosition.State(new CitizenPopulation.Identity(child, HOME), none(),
                        none(), some(new CitizenLifeProfile(sex, 1L - adolescent)));
                var incomplete = new CitizenPosition.State(new CitizenPopulation.Identity(unprofiled, HOME), none());
                CitizenSpatialArchive.save(file, new CitizenSpatialArchive.Snapshot(16,
                        List.of(new CitizenSpatialArchive.Partition(none(), List.of(teacher, retired, incomplete)),
                                new CitizenSpatialArchive.Partition(none(), List.of(student, younger)))));
                var initial = Files.readAllBytes(file);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.isResident(HOME, learner));
                    assertFalse(session.isResident(new UUID(9, 9), learner));
                    assertFalse(session.isResident(HOME, new UUID(9, 10)));
                    assertTrue(session.rest(learner).isNone());
                    assertTrue(session.teachSkill(HOME, mentor, mentor, trade).isErr());
                    assertTrue(session.teachSkill(new UUID(9, 9), mentor, learner, trade).isErr());
                    assertTrue(session.teachSkill(HOME, mentor, child, trade).isErr());
                    assertTrue(session.teachSkill(HOME, mentor, learner, mining).isErr());
                    var beforeRefusal = session.skills(learner);
                    assertEquals(CitizenSkillStorage.Admission.INVALID_MENTOR,
                            session.teachSkill(HOME, unprofiled, learner, trade).err().toOptional().orElseThrow());
                    assertEquals(beforeRefusal, session.skills(learner));
                    assertFalse(session.checkpoint());
                    assertArrayEquals(initial, Files.readAllBytes(file));
                    assertTrue(session.teachSkill(HOME, mentor, new UUID(9, 10), trade).isErr());
                    assertFalse(session.isDirty());
                    assertTrue(session.awardWork(HOME, learner, trade, 1).isErr());
                    assertEquals(empty.gain(trade, 10), session.teachSkill(HOME, elder, learner, trade)
                            .ok().toOptional().orElseThrow());
                    for (int i = 0; i < 20; i++) assertTrue(session.teachSkill(HOME, mentor, learner, trade).isOk());
                    assertEquals(some(empty.gain(trade, 100)), session.skills(learner));
                    var evidence = session.education(learner).toOptional().orElseThrow();
                    assertEquals(100, evidence.taughtExperience(trade));
                    assertTrue(evidence.certified(trade));
                    assertEquals(0, session.education(mentor).toOptional().orElseThrow().taughtExperience(trade));
                    assertEquals(some(skilled), session.skills(mentor));
                    assertEquals(some(skilled), session.skills(elder));
                    assertTrue(session.checkpoint());
                    assertTrue(session.teachSkill(HOME, mentor, learner, trade).isOk());
                    assertEquals(some(evidence), session.education(learner));
                    assertFalse(session.isDirty());
                    session.advanceDemography(42, 1, 0, id -> true);
                    assertTrue(session.teachSkill(HOME, mentor, child, trade).isOk());
                    session.advanceDemography(42, CitizenLifeProfile.ADULT_AGE_DAYS - adolescent, 0, id -> true);
                    assertTrue(session.teachSkill(HOME, mentor, learner, trade).isErr());
                    assertTrue(session.awardWork(HOME, learner, trade, 20).isOk());
                    assertTrue(session.checkpoint());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(some(empty.gain(trade, 120)), session.skills(learner));
                    assertEquals(100, session.education(learner).toOptional().orElseThrow().taughtExperience(trade));
                    assertTrue(session.education(learner).toOptional().orElseThrow().certified(trade));
                    assertEquals(10, session.education(child).toOptional().orElseThrow().taughtExperience(trade));
                    assertEquals(some(empty.gain(trade, 10)), session.skills(child));
                    assertEquals(some(skilled), session.skills(mentor));
                    assertFalse(session.isDirty());
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void lessonAddsMissingEducationWithoutLosingExistingSkillOrDerivedMemoryAccounting() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("lesson-existing-skill-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var mentor = new UUID(3, 41);
                var learner = new UUID(3, 42);
                var trade = CitizenSkills.Trade.BUILDER;
                var sex = CitizenLifeProfile.Sex.FEMALE;
                var original = CitizenSkills.EMPTY.gain(trade, 20);
                var teacher = new CitizenPosition.State(new CitizenPopulation.Identity(mentor, HOME), none(),
                        none(), some(new CitizenLifeProfile(sex, -25L * 365)), none(), 0,
                        some(CitizenSkills.EMPTY.gain(trade, 3000)));
                var student = new CitizenPosition.State(new CitizenPopulation.Identity(learner, HOME), none(),
                        none(), some(new CitizenLifeProfile(sex, -CitizenLifeProfile.ADOLESCENT_AGE_DAYS)),
                        none(), 0, some(original));
                CitizenSpatialArchive.save(file, new CitizenSpatialArchive.Snapshot(16,
                        List.of(new CitizenSpatialArchive.Partition(none(), List.of(teacher, student)))));
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(some(original), session.skills(learner));
                    assertEquals(0, session.education(learner).unwrapOr(CitizenEducation.EMPTY).taughtExperience(trade));
                    assertEquals(2, session.projectionBatch(0, 2).candidates().size());
                    session.agePopulationBySettlement();
                    assertTrue(session.projectionOrderReservedBytes() > 0);
                    assertTrue(session.demographicSnapshotReservedBytes() > 0);
                    var updated = session.teachSkill(HOME, mentor, learner, trade).ok().toOptional().orElseThrow();
                    assertEquals(30, updated.experience(trade));
                    assertEquals(10, session.education(learner).toOptional().orElseThrow().taughtExperience(trade));
                    assertEquals(0, session.projectionOrderReservedBytes());
                    assertEquals(0, session.demographicSnapshotReservedBytes());
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(some(original.gain(trade, 10)), session.skills(learner));
                    assertEquals(10, session.education(learner).toOptional().orElseThrow().taughtExperience(trade));
                    assertFalse(session.isDirty());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void directLifeProfileSurvivesReloadAndInvalidWorkNeverDirtiesTheWorld() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("profile-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                var citizen = CitizenWorldContracts.initialIdentity(HOME, 0);
                CitizenLifeProfile original;
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    original = session.lifeProfile(citizen).toOptional().orElseThrow();
                    assertEquals(CitizenLifeProfile.Sex.FEMALE, original.sex());
                    assertEquals(CitizenLifeProfile.Stage.ADULT, original.stage(session.day()));
                    assertTrue(session.lifeProfile(MOTHER).isNone());
                    assertTrue(session.checkpoint());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(some(original), session.lifeProfile(citizen));
                    var before = session.skills(citizen);
                    assertThrows(IllegalArgumentException.class,
                            () -> session.awardWork(HOME, citizen, CitizenSkills.Trade.BUILDER, 0));
                    assertThrows(IllegalArgumentException.class,
                            () -> session.awardWork(HOME, citizen, CitizenSkills.Trade.BUILDER, -1));
                    assertEquals(before, session.skills(citizen));
                    assertFalse(session.isDirty());
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void saturatedAwardDoesNotRewriteTheCheckpointOrSuppressAnotherResidentsAward() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("saturated-skill-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var builder = CitizenWorldContracts.initialIdentity(HOME, 0);
                var neighbor = CitizenWorldContracts.initialIdentity(HOME, 1);
                var trade = CitizenSkills.Trade.BUILDER;
                int cap = CitizenSkills.MAX_EXPERIENCE;
                var saturated = CitizenSkills.EMPTY.gain(trade, cap);
                var neighborSkill = CitizenSkills.EMPTY.gain(trade, 1);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    assertEquals(saturated, session.awardWork(HOME, builder, trade, Integer.MAX_VALUE)
                            .ok().toOptional().orElseThrow());
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
                byte[] original = Files.readAllBytes(file);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(some(saturated), session.skills(builder));
                    assertEquals(saturated, session.awardWork(HOME, builder, trade, 1)
                            .ok().toOptional().orElseThrow());
                    assertFalse(session.isDirty());
                    assertFalse(session.checkpoint());
                    assertArrayEquals(original, Files.readAllBytes(file));

                    assertEquals(neighborSkill, session.awardWork(HOME, neighbor, trade, 1)
                            .ok().toOptional().orElseThrow());
                    assertEquals(some(saturated), session.skills(builder));
                    assertTrue(session.isDirty());
                    assertTrue(session.checkpoint());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(some(saturated), session.skills(builder));
                    assertEquals(some(neighborSkill), session.skills(neighbor));
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void learnedSkillsFollowCitizenAcrossMigrationAndCheckpoint() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("skills-world-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var worker = CitizenWorldContracts.initialIdentity(HOME, 0);
                var other = CitizenWorldContracts.initialIdentity(HOME, 1);
                var trade = io.github.f000nkkk.livingrealms.core.settlement.CitizenSkills.Trade.BUILDER;
                var empty = io.github.f000nkkk.livingrealms.core.settlement.CitizenSkills.EMPTY;
                var learned = empty.gain(trade, 500);
                var west = new CitizenPosition.Rest(new BlockPoint(-1, 64, 0), 512);
                var east = new CitizenPosition.Rest(new BlockPoint(1, 64, 0), 0);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    assertTrue(session.skills(MOTHER).isNone());
                    assertEquals(some(empty), session.skills(worker));
                    assertTrue(session.awardWork(new UUID(9, 9), worker, trade, 1).isErr());
                    assertTrue(session.placeRest(worker, WORLD, west, 8).isOk());
                    assertTrue(session.checkpoint());
                    assertEquals(learned, session.awardWork(HOME, worker, trade, 500).ok().toOptional().orElseThrow());
                    assertTrue(session.isDirty());
                    assertEquals(some(learned), session.skills(worker));
                    assertEquals(some(empty), session.skills(other));
                    var previous = session.referenceFor(worker);
                    assertTrue(session.placeRest(worker, WORLD, east, 8).isOk());
                    assertNotEquals(previous, session.referenceFor(worker));
                    assertEquals(some(learned), session.skills(worker));
                    assertTrue(session.positionedCitizens(HOME).stream().anyMatch(row ->
                            row.identity().citizen().equals(worker) && row.skills().equals(some(learned))));
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(some(learned), session.skills(worker));
                    assertEquals(some(empty), session.skills(other));
                    assertTrue(session.matchesRest(HOME, worker, east));
                    assertFalse(session.isDirty());
                    session.advanceDemography(42, 70L * 365, 0, id -> true);
                    assertTrue(session.awardWork(HOME, worker, trade, 10).isErr());
                    assertEquals(some(learned), session.skills(worker));
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void exactProjectionRestAuthorizationFollowsPlacementAndMembership() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("exact-rest-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                var old = new CitizenPosition.Rest(new BlockPoint(-1, 64, 0), 512);
                var next = new CitizenPosition.Rest(new BlockPoint(1, 64, 0), 0);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertFalse(session.matchesRest(HOME, MOTHER, old));
                    assertTrue(session.admit(MOTHER, HOME).isOk());
                    assertFalse(session.matchesRest(HOME, MOTHER, old));
                    assertTrue(session.placeRest(MOTHER, WORLD, old, 8).isOk());
                    assertTrue(session.matchesRest(HOME, MOTHER, old));
                    assertFalse(session.matchesRest(new UUID(9, 9), MOTHER, old));
                    assertFalse(session.matchesRest(HOME, MOTHER, new CitizenPosition.Rest(old.point(), 0)));
                    assertTrue(session.placeRest(MOTHER, WORLD, next, 8).isOk());
                    assertFalse(session.matchesRest(HOME, MOTHER, old));
                    assertTrue(session.matchesRest(HOME, MOTHER, next));
                    assertEquals(0, session.demographicSnapshotReservedBytes());
                    assertTrue(session.checkpoint());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.matchesRest(HOME, MOTHER, next));
                    assertFalse(session.matchesRest(HOME, MOTHER, old));
                    assertFalse(session.isDirty());
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void authoritativeWorkEligibilityFollowsCurrentDayAndSettlementWithoutAppearance() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("work-age-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                var young = new UUID(3, 21);
                var senior = new UUID(3, 22);
                var unknown = new UUID(3, 23);
                var future = new UUID(3, 24);
                int adult = CitizenLifeProfile.ADULT_AGE_DAYS;
                int elder = CitizenLifeProfile.ELDER_AGE_DAYS;
                var sex = CitizenLifeProfile.Sex.FEMALE;
                java.util.function.BiFunction<UUID, Long, CitizenPosition.State> row = (id, born) ->
                        new CitizenPosition.State(new CitizenPopulation.Identity(id, HOME), none(),
                                none(), some(new CitizenLifeProfile(sex, born)));
                CitizenSpatialArchive.save(file, new CitizenSpatialArchive.Snapshot(16,
                        List.of(new CitizenSpatialArchive.Partition(none(), List.of(
                                row.apply(young, 1L - adult), row.apply(senior, 2L - elder),
                                row.apply(future, Long.MAX_VALUE),
                                new CitizenPosition.State(new CitizenPopulation.Identity(unknown, HOME), none()))))));
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertFalse(session.canWork(HOME, young));
                    assertTrue(session.canWork(HOME, senior));
                    assertFalse(session.canWork(new UUID(9, 9), senior));
                    assertFalse(session.canWork(HOME, unknown));
                    assertFalse(session.canWork(HOME, future));
                    assertFalse(session.canWork(HOME, new UUID(9, 10)));
                    assertTrue(session.appearance(senior).isNone());
                    assertEquals(0, session.demographicSnapshotReservedBytes());
                    session.advanceDemography(42, 1, 0, id -> true);
                    assertTrue(session.canWork(HOME, young));
                    assertTrue(session.canWork(HOME, senior));
                    session.advanceDemography(42, 2, 0, id -> true);
                    assertFalse(session.canWork(HOME, senior));
                    assertTrue(session.canWork(HOME, young));
                    assertEquals(0, session.demographicSnapshotReservedBytes());
                    assertTrue(session.checkpoint());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.canWork(HOME, young));
                    assertFalse(session.canWork(HOME, senior));
                    assertFalse(session.isDirty());
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void agePopulationTracksAllStagesFutureAndUnknownWithoutChangingPairingRules() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("age-population-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                var first = new UUID(3, 10);
                var unknown = new UUID(3, 11);
                var future = new UUID(3, 12);
                // No genome or lineage: counted in the age distribution but never a parent.
                CitizenSpatialArchive.save(file, new CitizenSpatialArchive.Snapshot(16,
                        List.of(new CitizenSpatialArchive.Partition(none(), List.of(
                                new CitizenPosition.State(new CitizenPopulation.Identity(first, HOME), none(),
                                        none(), some(new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 0))),
                                new CitizenPosition.State(new CitizenPopulation.Identity(unknown, HOME), none()),
                                new CitizenPosition.State(new CitizenPopulation.Identity(future, HOME), none(),
                                        none(), some(new CitizenLifeProfile(CitizenLifeProfile.Sex.MALE, 1))))))));
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    var initial = session.agePopulationBySettlement();
                    assertEquals(Map.of(HOME, new WorldSpatialCitizenSession.AgePopulation(1, 0, 0, 0, 0, 1, 1)), initial);
                    assertThrows(UnsupportedOperationException.class, initial::clear);
                    long cache = session.demographicSnapshotReservedBytes();
                    assertTrue(cache > 0);
                    session.advanceDemography(42, 1, 0, id -> true);
                    assertEquals(new WorldSpatialCitizenSession.AgePopulation(2, 0, 0, 0, 0, 0, 1),
                            session.agePopulationBySettlement().get(HOME));
                    session.advanceDemography(42, CitizenLifeProfile.CHILD_AGE_DAYS, 0, id -> true);
                    assertEquals(new WorldSpatialCitizenSession.AgePopulation(1, 1, 0, 0, 0, 0, 1),
                            session.agePopulationBySettlement().get(HOME));
                    session.advanceDemography(42, CitizenLifeProfile.ADOLESCENT_AGE_DAYS + 1L, 0, id -> true);
                    assertEquals(new WorldSpatialCitizenSession.AgePopulation(0, 0, 2, 0, 0, 0, 1),
                            session.agePopulationBySettlement().get(HOME));
                    session.advanceDemography(42, CitizenLifeProfile.ADULT_AGE_DAYS + 1L, 0, id -> true);
                    assertEquals(new WorldSpatialCitizenSession.AgePopulation(0, 0, 0, 2, 0, 0, 1),
                            session.agePopulationBySettlement().get(HOME));
                    assertEquals(new WorldSpatialCitizenSession.PairingReport(0, 0),
                            session.planFamilies(42, 8, (a, b) -> fail("Incomplete profiles"), id -> true));
                    session.advanceDemography(42, CitizenLifeProfile.ELDER_AGE_DAYS + 1L, 0, id -> true);
                    var finalCounts = Map.of(HOME, new WorldSpatialCitizenSession.AgePopulation(0, 0, 0, 0, 2, 0, 1));
                    assertEquals(finalCounts, session.agePopulationBySettlement());
                    assertEquals(cache, session.demographicSnapshotReservedBytes());
                    assertEquals(Map.of(HOME, new WorldSpatialCitizenSession.AgePopulation(1, 0, 0, 0, 0, 1, 1)), initial);
                    session.releaseDemographicSnapshot();
                    try (var pressure = new io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope(budget, backend)) {
                        pressure.allocateArena(Math.toIntExact(budget.availableBytes())).ok().toOptional().orElseThrow();
                        long before = budget.reservedBytes();
                        assertEquals(finalCounts, session.agePopulationBySettlement());
                        assertEquals(finalCounts, session.agePopulationBySettlement());
                        assertEquals(0, session.demographicSnapshotReservedBytes());
                        assertEquals(before, budget.reservedBytes());
                    }
                    assertEquals(finalCounts, session.agePopulationBySettlement());
                    assertEquals(cache, session.demographicSnapshotReservedBytes());
                    assertTrue(session.checkpoint());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(Map.of(HOME, new WorldSpatialCitizenSession.AgePopulation(0, 0, 0, 0, 2, 0, 1)),
                            session.agePopulationBySettlement());
                    assertFalse(session.isDirty());
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void ageIndexDoesNotScheduleAWrappedTransitionAtTheFinalWorldDay() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("age-final-day-" + backend + ".lrsp");
            long horizon = Long.MAX_VALUE;
            var future = new WorldSpatialCitizenSession.AgePopulation(0, 0, 0, 0, 0, 2, 0);
            var halfway = new WorldSpatialCitizenSession.AgePopulation(1, 0, 0, 0, 0, 1, 0);
            var twoInfants = new WorldSpatialCitizenSession.AgePopulation(2, 0, 0, 0, 0, 0, 0);
            try (var settlements = settlements(budget)) {
                var lineage = some((CitizenLineage) new CitizenLineage.Founder());
                var residents = List.of(
                        new CitizenPosition.State(new CitizenPopulation.Identity(MOTHER, HOME), none(),
                                some(CitizenGenetics.founder(42, MOTHER)),
                                some(new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, horizon - 1)), lineage),
                        new CitizenPosition.State(new CitizenPopulation.Identity(FATHER, HOME), none(),
                                some(CitizenGenetics.founder(42, FATHER)),
                                some(new CitizenLifeProfile(CitizenLifeProfile.Sex.MALE, horizon)), lineage));
                CitizenSpatialArchive.save(file, new CitizenSpatialArchive.Snapshot(16,
                        List.of(new CitizenSpatialArchive.Partition(none(), residents)), horizon - 2, List.of()));
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    var before = session.agePopulationBySettlement();
                    assertEquals(Map.of(HOME, future), before);
                    long retained = session.demographicSnapshotReservedBytes();
                    assertTrue(retained > 0);
                    session.advanceDemography(42, horizon - 1, 0, id -> fail("No births queued"));
                    assertEquals(Map.of(HOME, halfway), session.agePopulationBySettlement());
                    session.advanceDemography(42, horizon, 0, id -> fail("No births queued"));
                    assertEquals(Map.of(HOME, twoInfants), session.agePopulationBySettlement());
                    assertEquals(Map.of(HOME, future), before);
                    assertEquals(retained, session.demographicSnapshotReservedBytes());
                    assertEquals(new WorldSpatialCitizenSession.PairingReport(0, 0),
                            session.planFamilies(42, 8, (a, b) -> fail("Infants cannot be paired"), id -> true));
                    session.releaseDemographicSnapshot();
                    assertEquals(Map.of(HOME, twoInfants), session.agePopulationBySettlement());
                    assertTrue(session.checkpoint());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(horizon, session.day());
                    assertEquals(Map.of(HOME, twoInfants), session.agePopulationBySettlement());
                    assertFalse(session.isDirty());
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void adultIndexAppliesExactTransitionsAndSkippedAgeIntervals() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("adult-transitions-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                var first = new UUID(3, 1);
                var elder = new UUID(3, 2);
                var second = new UUID(3, 3);
                var later = new UUID(3, 4);
                var future = new UUID(3, 5);
                var ancient = new UUID(3, 6);
                int adult = CitizenLifeProfile.ADULT_AGE_DAYS;
                int old = CitizenLifeProfile.ELDER_AGE_DAYS;
                var lineage = some((CitizenLineage) new CitizenLineage.Founder());
                java.util.function.BiFunction<UUID, CitizenLifeProfile, CitizenPosition.State> row = (id, life) ->
                        new CitizenPosition.State(new CitizenPopulation.Identity(id, HOME), none(),
                                some(CitizenGenetics.founder(42, id)), some(life), lineage);
                CitizenSpatialArchive.save(file, new CitizenSpatialArchive.Snapshot(16,
                        List.of(new CitizenSpatialArchive.Partition(none(), List.of(
                                row.apply(first, new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 1L - adult)),
                                row.apply(elder, new CitizenLifeProfile(CitizenLifeProfile.Sex.MALE, 3L - old)),
                                row.apply(second, new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 4L - adult)),
                                row.apply(later, new CitizenLifeProfile(CitizenLifeProfile.Sex.MALE, 4L - adult)),
                                row.apply(future, new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, Long.MAX_VALUE)),
                                row.apply(ancient, new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, -old)))))));
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    var visited = new java.util.ArrayList<List<UUID>>();
                    java.util.function.BiPredicate<UUID, UUID> reject = (a, b) -> {
                        visited.add(List.of(a, b));
                        return false;
                    };
                    assertEquals(0, session.planFamilies(42, 16, reject, id -> true).inspected());
                    long retained = session.demographicSnapshotReservedBytes();
                    assertTrue(retained > 0);
                    session.advanceDemography(42, 1, 0, id -> true);
                    assertEquals(1, session.planFamilies(42, 16, reject, id -> true).inspected());
                    assertEquals(List.of(List.of(first, elder)), visited);
                    visited.clear();
                    session.advanceDemography(42, 2, 0, id -> true);
                    assertEquals(1, session.planFamilies(42, 16, reject, id -> true).inspected());
                    assertEquals(List.of(List.of(first, elder)), visited);
                    assertEquals(retained, session.demographicSnapshotReservedBytes());
                    visited.clear();
                    session.advanceDemography(42, 3, 0, id -> true);
                    assertEquals(0, session.planFamilies(42, 16, reject, id -> true).inspected());
                    assertTrue(visited.isEmpty());
                    session.advanceDemography(42, 4, 0, id -> true);
                    assertEquals(2, session.planFamilies(42, 16, reject, id -> true).inspected());
                    assertEquals(List.of(List.of(first, later), List.of(second, later)), visited);
                    visited.clear();
                    session.releaseDemographicSnapshot();
                    try (var pressure = new io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope(budget, backend)) {
                        pressure.allocateArena(Math.toIntExact(budget.availableBytes())).ok().toOptional().orElseThrow();
                        assertEquals(2, session.planFamilies(42, 16, reject, id -> true).inspected());
                        assertEquals(List.of(List.of(first, later), List.of(second, later)), visited);
                        assertEquals(0, session.demographicSnapshotReservedBytes());
                    }
                    visited.clear();
                    assertEquals(2, session.planFamilies(42, 16, reject, id -> true).inspected());
                    session.advanceDemography(42, 4L + old, 0, id -> true);
                    visited.clear();
                    assertEquals(0, session.planFamilies(42, 16, reject, id -> true).inspected());
                    assertTrue(visited.isEmpty());

                    // The last representable birth day has no representable
                    // later age boundary: wrapping it must not make an adult.
                    session.advanceDemography(42, Long.MAX_VALUE - 1, 0, id -> true);
                    assertEquals(1, session.agePopulationBySettlement().get(HOME).notYetBorn());
                    session.advanceDemography(42, Long.MAX_VALUE, 0, id -> true);
                    var finalDay = session.agePopulationBySettlement().get(HOME);
                    assertEquals(new WorldSpatialCitizenSession.AgePopulation(1, 0, 0, 0, 5, 0, 0), finalDay);
                    assertEquals(0, session.planFamilies(42, 16, reject, id -> true).inspected());
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void incompleteProfilesCannotParticipateInDemographyUntilEligible() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("partial-profiles-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var adult = some(new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, -25L * 365));
                var future = some(new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 1));
                var lineage = some((CitizenLineage) new CitizenLineage.Founder());
                UUID noLife = new UUID(2, 1);
                UUID noGenome = new UUID(2, 2);
                UUID noLineage = new UUID(2, 3);
                UUID futureBirth = new UUID(2, 4);
                var rows = List.of(
                        new CitizenPosition.State(new CitizenPopulation.Identity(noLife, HOME), none(),
                                some(CitizenGenetics.founder(123, noLife)), none(), lineage),
                        new CitizenPosition.State(new CitizenPopulation.Identity(noGenome, HOME), none(),
                                none(), adult, lineage),
                        new CitizenPosition.State(new CitizenPopulation.Identity(noLineage, HOME), none(),
                                some(CitizenGenetics.founder(123, noLineage)), adult, none()),
                        new CitizenPosition.State(new CitizenPopulation.Identity(futureBirth, HOME), none(),
                                some(CitizenGenetics.founder(123, futureBirth)), future, lineage),
                        new CitizenPosition.State(new CitizenPopulation.Identity(FATHER, HOME), none(),
                                some(CitizenGenetics.founder(123, FATHER)),
                                some(new CitizenLifeProfile(CitizenLifeProfile.Sex.MALE, -25L * 365)), lineage));
                CitizenSpatialArchive.save(file, new CitizenSpatialArchive.Snapshot(16,
                        List.of(new CitizenSpatialArchive.Partition(none(), rows))));
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.appearance(noLife).isNone());
                    assertTrue(session.appearance(noGenome).isNone());
                    assertTrue(session.appearance(futureBirth).isNone());
                    assertTrue(session.appearance(noLineage).isSome());
                    assertTrue(session.lineage(noLineage).isNone());
                    assertEquals(lineage, session.lineage(noLife));
                    assertEquals(Map.of(HOME, 5), session.populationBySettlement());
                    assertEquals(new WorldSpatialCitizenSession.PairingReport(0, 0),
                            session.planFamilies(123, 32, (a, b) -> fail("No eligible mother"), id -> true));
                    assertFalse(session.isDirty());
                    session.advanceDemography(123, 20L * 365, 0, id -> true);
                    assertTrue(session.appearance(futureBirth).isSome());
                    assertEquals(1, session.planFamilies(123, 32, (a, b) -> true, id -> true).scheduled());
                }
                assertEquals(baseline, budget.reservedBytes());
                var registryOnly = budget.child(4 * 64);
                assertThrows(IOException.class, () ->
                        WorldSpatialCitizenSession.open(file, settlements, registryOnly, backend, config(4)));
                assertEquals(0, registryOnly.reservedBytes());
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void disabledDemographyPreservesCachesAndDueReservationsAcrossReload() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("disabled-demography-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                CitizenBirthEvent event;
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    event = session.scheduleBirth(42, mother, father, true).ok().toOptional().orElseThrow();
                    session.agePopulationBySettlement();
                    session.projectionBatch(0, 4);
                    assertTrue(session.checkpoint());
                    long retained = budget.reservedBytes();
                    long demographicBytes = session.demographicSnapshotReservedBytes();
                    long projectionBytes = session.projectionOrderReservedBytes();
                    var expected = new WorldSpatialCitizenSession.DemographyReport(
                            new CitizenBirthQueue.Report(0, 0, 0, 1),
                            new WorldSpatialCitizenSession.PairingReport(0, 0));
                    assertEquals(expected, session.simulateDay(42, 0, 0, 0,
                            id -> fail("No resource observation"), (a, b) -> fail("No pairing")));
                    assertFalse(session.isDirty());
                    assertEquals(expected, session.simulateDay(42, event.dueDay(), 0, 0,
                            id -> fail("No resource observation"), (a, b) -> fail("No pairing")));
                    assertEquals(event.dueDay(), session.day());
                    assertEquals(demographicBytes, session.demographicSnapshotReservedBytes());
                    assertEquals(projectionBytes, session.projectionOrderReservedBytes());
                    assertEquals(retained, budget.reservedBytes());
                    assertEquals(4, session.count());
                    assertTrue(session.isDirty());
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(event.dueDay(), session.day());
                    assertEquals(1, session.pendingBirths());
                    assertEquals(1, session.simulateDay(42, session.day(), 1, 0,
                            id -> new CitizenWorldContracts.ResourceObservation(true, 1000, 5),
                            (a, b) -> fail("No pairing")).births().completed());
                    assertTrue(session.residentIds(HOME).contains(event.id()));
                    assertEquals(0, session.pendingBirths());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void transientFamilyPlanningRespectsSupplyAndHouseholdsUnderMemoryPressure() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("transient-family-planning-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                var otherMother = CitizenWorldContracts.initialIdentity(HOME, 1);
                var otherFather = CitizenWorldContracts.initialIdentity(HOME, 3);
                java.util.function.BiPredicate<UUID, UUID> eligible = (a, b) ->
                        (a.equals(mother) && b.equals(father)) || (a.equals(otherMother) && b.equals(otherFather));
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    assertTrue(session.checkpoint());
                    try (var pressure = new io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope(budget, backend)) {
                        pressure.allocateArena(Math.toIntExact(budget.availableBytes())).ok().toOptional().orElseThrow();
                        int[] reads = {0};
                        assertEquals(1, session.simulateDay(42, 0, 0, 4, id -> {
                            reads[0]++;
                            return new CitizenWorldContracts.ResourceObservation(true, 1000, 5);
                        }, eligible).pairs().scheduled());
                        assertEquals(1, reads[0]);
                        assertEquals(1, session.pendingBirths());
                        assertEquals(0, session.demographicSnapshotReservedBytes());
                        assertEquals(0, session.simulateDay(42, 0, 0, 4,
                                id -> new CitizenWorldContracts.ResourceObservation(true, 1000, 5),
                                eligible).pairs().scheduled());
                        assertEquals(1, session.simulateDay(42, 0, 0, 4,
                                id -> new CitizenWorldContracts.ResourceObservation(true, 1000, 6),
                                eligible).pairs().scheduled());
                        assertEquals(2, session.pendingBirths());
                        assertEquals(0, session.demographicSnapshotReservedBytes());
                        assertTrue(session.householdAllows(mother, father));
                        assertTrue(session.householdAllows(otherMother, otherFather));
                        assertFalse(session.householdAllows(mother, otherFather));
                        assertEquals(0, session.demographicSnapshotReservedBytes());
                    }
                    assertTrue(session.householdAllows(mother, father));
                    assertTrue(session.demographicSnapshotReservedBytes() > 0);
                    assertEquals(2, session.pendingBirths());
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(2, session.pendingBirths());
                    assertTrue(session.householdAllows(otherMother, otherFather));
                    assertFalse(session.householdAllows(mother, otherFather));
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void resourceDemandIncreasesOnlyForSuccessfulReservationsWithinOneCycle() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("reservation-demand-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                var otherMother = CitizenWorldContracts.initialIdentity(HOME, 1);
                var otherFather = CitizenWorldContracts.initialIdentity(HOME, 3);
                java.util.function.BiPredicate<UUID, UUID> eligible = (a, b) ->
                        (a.equals(mother) && b.equals(father)) || (a.equals(otherMother) && b.equals(otherFather));
                var fiveBeds = new CitizenWorldContracts.ResourceObservation(true, 1000, 5);
                var sixBeds = new CitizenWorldContracts.ResourceObservation(true, 1000, 6);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    assertEquals(1, session.simulateDay(123, 0, 0, 4, id -> fiveBeds, eligible).pairs().scheduled());
                    assertEquals(1, session.pendingBirths());
                    assertEquals(0, session.simulateDay(123, 0, 0, 4, id -> fiveBeds, eligible).pairs().scheduled());
                    assertEquals(1, session.simulateDay(123, 0, 0, 4, id -> sixBeds, eligible).pairs().scheduled());
                    assertEquals(2, session.pendingBirths());
                    assertTrue(session.checkpoint());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    int[] reads = {0};
                    var report = session.simulateDay(123, 280, 8, 4, id -> {
                        reads[0]++;
                        return sixBeds;
                    }, eligible);
                    assertEquals(2, report.births().completed());
                    assertEquals(0, report.pairs().scheduled());
                    assertEquals(1, reads[0]);
                    assertEquals(Map.of(HOME, 6), session.populationBySettlement());
                    assertEquals(0, session.pendingBirths());
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
                var normal = config(8);
                var queueLimited = new WorldSpatialCitizenSession.Configuration(8, 16, 1,
                        normal.storage(), normal.routing());
                try (var session = WorldSpatialCitizenSession.open(
                        directory.resolve("queue-limited-" + backend + ".lrsp"), settlements, budget, backend, queueLimited)) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    var first = session.simulateDay(123, 0, 0, 4, id -> sixBeds, eligible);
                    assertEquals(1, first.pairs().scheduled());
                    assertEquals(1, session.pendingBirths());
                    assertTrue(session.checkpoint());
                    assertEquals(0, session.simulateDay(123, 0, 0, 4, id -> sixBeds, eligible).pairs().scheduled());
                    assertFalse(session.isDirty());
                    var next = session.simulateDay(123, 280, 8, 4, id -> sixBeds, eligible);
                    assertEquals(1, next.births().completed());
                    assertEquals(1, next.pairs().scheduled());
                    assertEquals(5, session.count());
                    assertEquals(1, session.pendingBirths());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void founderProfileRepairReclaimsOptionalCachesWithoutChangingMembership() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("founder-profile-cache-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var founders = java.util.stream.IntStream.range(0, 4)
                        .mapToObj(i -> CitizenWorldContracts.initialIdentity(HOME, i)).sorted().toList();
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    for (var founder : founders) assertTrue(session.admit(founder, HOME).isOk());
                    assertTrue(session.checkpoint());
                    var refs = founders.stream().map(session::referenceFor).toList();
                    assertEquals(4, session.projectionBatch(0, 4).candidates().size());
                    assertEquals(4, session.agePopulationBySettlement().get(HOME).unknown());
                    assertTrue(session.projectionOrderReservedBytes() > 0);
                    assertTrue(session.demographicSnapshotReservedBytes() > 0);
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    assertEquals(0, session.projectionOrderReservedBytes());
                    assertEquals(0, session.demographicSnapshotReservedBytes());
                    assertEquals(refs, founders.stream().map(session::referenceFor).toList());
                    assertEquals(founders, session.residentIds(HOME));
                    assertEquals(4, session.agePopulationBySettlement().get(HOME).adults());
                    assertEquals(4, session.projectionBatch(0, 4).candidates().size());
                    long withCaches = budget.reservedBytes();
                    assertTrue(session.checkpoint());
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    assertEquals(withCaches, budget.reservedBytes());
                    assertFalse(session.isDirty());
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(founders, session.residentIds(HOME));
                    assertEquals(4, session.agePopulationBySettlement().get(HOME).adults());
                    assertTrue(founders.stream().allMatch(id -> session.appearance(id).isSome()));
                    assertFalse(session.isDirty());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void refusesFounderCrewWhenCapacityOrIdentityConflictsBeforeMutation() throws IOException {
        UUID other = new UUID(0, 70);
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            try (var settlements = WorldSettlementSession.open(directory.resolve("crew-conflict-settlements.lrzn"),
                    Map.of(WORLD, new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(400, 319, 100))),
                    2, budget)) {
                assertTrue(settlements.found(HOME, MOTHER, WORLD, CENTER).isOk());
                assertTrue(settlements.found(other, FATHER, WORLD, new BlockPoint(240, 64, 0)).isOk());
                long baseline = budget.reservedBytes();
                try (var session = WorldSpatialCitizenSession.open(
                        directory.resolve("crew-conflict-" + backend + ".lrsp"), settlements, budget, backend, config(1))) {
                    var conflict = CitizenWorldContracts.initialIdentity(HOME, 0);
                    assertTrue(session.admit(conflict, other).isOk());
                    assertTrue(session.checkpoint());
                    assertEquals(WorldSpatialCitizenSession.CrewAdmission.IDENTITY_CONFLICT,
                            session.ensureInitialCrew(HOME).err().toOptional().orElseThrow());
                    assertEquals(Map.of(other, 1), session.populationBySettlement());
                    assertFalse(session.isDirty());
                    for (int i = 0; i < 4; i++) {
                        assertTrue(session.admit(new UUID(3, i), HOME).isOk());
                    }
                    assertTrue(session.checkpoint());
                    assertEquals(WorldSpatialCitizenSession.CrewAdmission.CAPACITY,
                            session.ensureInitialCrew(other).err().toOptional().orElseThrow());
                    assertEquals(5, session.count());
                    assertFalse(session.isDirty());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void cancelledBirthReleasesDemandBeforeNextDueEventInSamePass() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("cancelled-demand-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                // The trusted queue accepts known identities, but biological preflight
                // cancels the deliberately reversed parents at delivery.
                var invalid = CitizenBirthEvent.schedule(HOME, father, mother, 0);
                var valid = CitizenBirthEvent.schedule(HOME, mother, father, 0);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    assertTrue(session.schedule(invalid).isOk());
                    assertTrue(session.schedule(valid).isOk());
                    assertTrue(session.checkpoint());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    int[] reads = {0};
                    var report = session.simulateDay(123, valid.dueDay(), 2, 0, id -> {
                        assertEquals(HOME, id);
                        reads[0]++;
                        // Four residents + two reservations initially exceed five beds.
                        return new CitizenWorldContracts.ResourceObservation(true, 105, 5);
                    }, (a, b) -> fail("Pairing disabled"));
                    assertEquals(2, report.births().inspected());
                    assertEquals(1, report.births().cancelled());
                    assertEquals(1, report.births().completed());
                    assertEquals(0, report.births().remaining());
                    assertEquals(1, reads[0]);
                    assertTrue(session.referenceFor(invalid.id()).isNone());
                    assertTrue(session.referenceFor(valid.id()).isSome());
                    assertEquals(Map.of(HOME, 5), session.populationBySettlement());
                    assertTrue(session.checkpoint());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(5, session.count());
                    assertEquals(0, session.pendingBirths());
                    assertTrue(session.referenceFor(valid.id()).isSome());
                    assertFalse(session.isDirty());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void projectionBatchesPreservePersistentOrderAcrossPartitionsAndReload() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("projection-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                UUID third = new UUID(0, 4);
                var west = new BlockPoint(-1, 64, 0);
                var east = new BlockPoint(0, 64, 0);
                var nether = new NamespacedId("minecraft", "the_nether");
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(Map.of(), session.placementBySettlement());
                    assertEquals(new WorldSpatialCitizenSession.ProjectionBatch(0, List.of()), session.projectionBatch(9, 3));
                    assertEquals(new WorldSpatialCitizenSession.ProjectionBatch(-7, List.of()), session.projectionBatch(-7, 0));
                    assertThrows(IllegalArgumentException.class, () -> session.projectionBatch(0, -1));
                    for (var id : List.of(third, FATHER, MOTHER)) assertTrue(session.admit(id, HOME).isOk());
                    assertTrue(session.placeRest(MOTHER, WORLD, new CitizenPosition.Rest(west, 512), 8).isOk());
                    assertTrue(session.placeRest(FATHER, WORLD, new CitizenPosition.Rest(east, 0), 8).isOk());
                    assertTrue(session.partitionCount() > 1);
                    assertEquals(Map.of(HOME, new CitizenWorldContracts.PopulationStatus(2, 1)), session.placementBySettlement());
                    assertEquals(List.of(MOTHER, FATHER), session.positionedCitizens(HOME).stream()
                            .map(row -> row.identity().citizen()).toList());
                    assertEquals(List.of(), session.positionedCitizens(new UUID(9, 9)));
                    assertTrue(session.transportCandidate(0, 3).isEmpty());
                    var batch = session.projectionBatch(-1, 2);
                    assertEquals(1, batch.nextIndex());
                    assertEquals(List.of(third, MOTHER), batch.candidates().stream()
                            .map(candidate -> candidate.state().identity().citizen()).toList());
                    assertFalse(batch.candidates().getFirst().matchesLocation(WORLD, west));
                    var candidate = batch.candidates().getLast();
                    assertEquals(candidate, session.transportCandidate(0, 3).orElseThrow());
                    assertTrue(session.transportCandidate(-1, 3).isEmpty());
                    assertTrue(session.transportCandidate(3, 3).isEmpty());
                    assertTrue(session.transportCandidate(0, 2).isEmpty());
                    assertTrue(candidate.matchesLocation(WORLD, west));
                    assertFalse(candidate.matchesLocation(nether, west));
                    assertFalse(candidate.matchesLocation(WORLD, east));
                    assertEquals(512, candidate.state().restOffset());
                    assertThrows(UnsupportedOperationException.class, () -> batch.candidates().clear());
                    assertTrue(session.checkpoint());
                    assertFalse(session.isDirty());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    var batch = session.projectionBatch(1, 100);
                    assertEquals(1, batch.nextIndex());
                    assertEquals(List.of(FATHER, third, MOTHER), batch.candidates().stream()
                            .map(candidate -> candidate.state().identity().citizen()).toList());
                    assertEquals(Map.of(HOME, new CitizenWorldContracts.PopulationStatus(2, 1)), session.placementBySettlement());
                    assertFalse(session.isDirty());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void cancellationWithoutDeliveryRefreshesReservationsForConception() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            try (var settlements = settlements(budget);
                 var session = WorldSpatialCitizenSession.open(directory.resolve("cancel-replan-" + backend + ".lrsp"),
                         settlements, budget, backend, config(8))) {
                assertTrue(session.ensureInitialCrew(HOME).isOk());
                var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                var invalid = CitizenBirthEvent.schedule(HOME, father, mother, 0);
                assertTrue(session.schedule(invalid).isOk());
                var result = session.simulateDay(123, invalid.dueDay(), 1, 4,
                        id -> new CitizenWorldContracts.ResourceObservation(true, 105, 5),
                        (a, b) -> a.equals(mother) && b.equals(father));
                assertEquals(0, result.births().completed());
                assertEquals(1, result.births().cancelled());
                assertEquals(1, result.pairs().scheduled());
                assertEquals(4, session.count());
                assertEquals(1, session.pendingBirths());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void detachedCheckpointAcknowledgesOnlyMatchingMutationVersion() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("async-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.admit(MOTHER, HOME).isOk());
                    var denied = budget.child(0);
                    assertTrue(session.prepareCheckpoint(denied).isErr());
                    assertEquals(0, denied.reservedBytes());
                    assertTrue(session.isDirty());
                    var checkpointBudget = budget.child(65536);
                    var ticket = session.prepareCheckpoint(checkpointBudget).ok().toOptional().orElseThrow()
                            .toOptional().orElseThrow();
                    assertTrue(checkpointBudget.reservedBytes() > 0);
                    assertThrows(IllegalStateException.class, () -> session.prepareCheckpoint(checkpointBudget));
                    assertThrows(IllegalStateException.class, session::checkpoint);
                    assertThrows(IllegalArgumentException.class, () -> session.finishCheckpoint(null));
                    assertTrue(session.admit(FATHER, HOME).isOk());
                    try (var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
                        executor.submit(() -> { ticket.write(); return null; }).get();
                    }
                    assertThrows(IllegalStateException.class, ticket::write);
                    assertTrue(session.finishCheckpoint(ticket));
                    assertThrows(IllegalArgumentException.class, () -> session.finishCheckpoint(ticket));
                    assertEquals(0, checkpointBudget.reservedBytes());
                    assertTrue(session.isDirty());
                    assertEquals(1, CitizenSpatialArchive.load(file).partitions().stream()
                            .mapToInt(partition -> partition.citizens().size()).sum());
                    var latest = session.prepareCheckpoint(checkpointBudget).ok().toOptional().orElseThrow()
                            .toOptional().orElseThrow();
                    latest.write();
                    assertTrue(session.finishCheckpoint(latest));
                    assertFalse(session.isDirty());
                    assertTrue(session.prepareCheckpoint(checkpointBudget).ok().toOptional().orElseThrow().isNone());
                    assertEquals(0, checkpointBudget.reservedBytes());
                    assertTrue(session.admit(new UUID(0, 4), HOME).isOk());
                    var cancelled = session.prepareCheckpoint(checkpointBudget).ok().toOptional().orElseThrow()
                            .toOptional().orElseThrow();
                    assertFalse(session.finishCheckpoint(cancelled));
                    assertThrows(IllegalStateException.class, cancelled::write);
                    assertTrue(session.isDirty());
                    assertEquals(0, checkpointBudget.reservedBytes());
                    assertTrue(session.checkpoint());
                    assertFalse(session.isDirty());
                    assertTrue(session.admit(new UUID(0, 5), HOME).isOk());
                    var abandoned = session.prepareCheckpoint(checkpointBudget).ok().toOptional().orElseThrow()
                            .toOptional().orElseThrow();
                    session.close();
                    assertEquals(0, checkpointBudget.reservedBytes());
                    assertThrows(IllegalStateException.class, abandoned::write);
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(3, session.count());
                    assertFalse(session.isDirty());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void rejectedReentrantMutationsPreserveCheckpointAndDerivedReservations() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("reentrant-shutdown-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                var secondMother = CitizenWorldContracts.initialIdentity(HOME, 1);
                var secondFather = CitizenWorldContracts.initialIdentity(HOME, 3);
                CitizenBirthEvent first;
                CitizenBirthEvent second;
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    first = session.scheduleBirth(42, mother, father, true).ok().toOptional().orElseThrow();
                    second = session.scheduleBirth(42, secondMother, secondFather, true).ok().toOptional().orElseThrow();
                    assertTrue(session.prepareTransportOccupancy());
                    var batch = session.projectionBatch(0, 4);
                    assertEquals(4, batch.candidates().size());
                    var checkpointBudget = budget.child(65536);
                    var ticket = session.prepareCheckpoint(checkpointBudget).ok().toOptional().orElseThrow()
                            .toOptional().orElseThrow();
                    long ticketBytes = checkpointBudget.reservedBytes();
                    assertTrue(ticketBytes > 0);
                    assertEquals(1, session.advanceDemography(42, first.dueDay(), 1, id -> {
                        assertEquals(HOME, id);
                        long retained = budget.reservedBytes();
                        long occupancy = session.occupancyReservedBytes();
                        long order = session.projectionOrderReservedBytes();
                        assertTrue(occupancy > 0);
                        assertTrue(order > 0);
                        assertThrows(IllegalStateException.class, session::close);
                        var intruder = new UUID(9, 9);
                        var rest = new CitizenPosition.Rest(CENTER, 0);
                        var trade = CitizenSkills.Trade.BUILDER;
                        assertThrows(IllegalStateException.class, () -> session.admit(intruder, HOME));
                        assertThrows(IllegalStateException.class, () -> session.ensureInitialCrew(HOME));
                        assertThrows(IllegalStateException.class, () -> session.awardWork(HOME, mother, trade, 1));
                        assertThrows(IllegalStateException.class, () -> session.teachSkill(HOME, mother, father, trade));
                        assertThrows(IllegalStateException.class, () -> session.placeRest(mother, WORLD, rest, 8));
                        assertThrows(IllegalStateException.class, () -> session.unplace(mother, 8));
                        assertThrows(IllegalStateException.class, () -> session.placeUnassigned(HOME, CENTER,
                                point -> fail("Mutation must fail before reading terrain"), 8));
                        assertThrows(IllegalStateException.class, () -> session.synchronize(mother, 8));
                        assertThrows(IllegalStateException.class, () -> session.maintainSpatial(batch, 8, 8));
                        assertThrows(IllegalStateException.class, () -> session.step(mother, WORLD, CENTER,
                                new BlockPoint(1, 64, 0), 8));
                        assertThrows(IllegalStateException.class, () -> session.schedule(second));
                        assertThrows(IllegalStateException.class, () -> session.scheduleBirth(42, mother, father, true));
                        assertThrows(IllegalStateException.class, () -> session.planFamilies(42, 4,
                                (x, y) -> fail("No pairing"), x -> fail("No resource read")));
                        assertThrows(IllegalStateException.class, () -> session.advanceDemography(42, session.day(), 0,
                                x -> fail("No recursive delivery")));
                        assertThrows(IllegalStateException.class, () -> session.simulateDay(42, session.day(), 0, 0,
                                x -> fail("No recursive simulation"), (x, y) -> fail("No pairing")));
                        assertThrows(IllegalStateException.class, () -> session.finishCheckpoint(ticket));
                        assertEquals(4, session.count());
                        assertEquals(2, session.pendingBirths());
                        assertTrue(session.referenceFor(intruder).isNone());
                        assertTrue(session.rest(mother).isNone());
                        assertEquals(some(CitizenSkills.EMPTY), session.skills(mother));
                        assertEquals(retained, budget.reservedBytes());
                        assertEquals(ticketBytes, checkpointBudget.reservedBytes());
                        assertEquals(occupancy, session.occupancyReservedBytes());
                        assertEquals(order, session.projectionOrderReservedBytes());
                        assertTrue(session.transportCandidate(0, 4).isPresent());
                        return true;
                    }).completed());
                    ticket.write();
                    assertTrue(session.finishCheckpoint(ticket));
                    assertEquals(0, checkpointBudget.reservedBytes());
                    assertTrue(session.isDirty());
                    assertEquals(2, CitizenSpatialArchive.load(file).births().size());

                    assertEquals(1, session.advanceDemography(42, second.dueDay(), 1, id -> {
                        assertEquals(HOME, id);
                        long retained = budget.reservedBytes();
                        assertThrows(IOException.class, () -> session.prepareCheckpoint(checkpointBudget));
                        assertEquals(0, checkpointBudget.reservedBytes());
                        assertEquals(retained, budget.reservedBytes());
                        assertThrows(IllegalStateException.class, session::checkpoint);
                        assertTrue(session.isDirty());
                        return true;
                    }).completed());
                    assertEquals(6, session.count());
                    assertEquals(0, session.pendingBirths());
                    assertEquals(0, session.projectionOrderReservedBytes());
                    assertTrue(session.checkpoint());
                    assertFalse(session.isDirty());
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(6, session.count());
                    assertEquals(0, session.pendingBirths());
                    assertTrue(session.residentIds(HOME).containsAll(List.of(first.id(), second.id())));
                    assertFalse(session.isDirty());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void failedDetachedWriteRetainsDirtyStateAndPermitsRetry() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("blocked-async-" + backend + ".lrsp");
            try (var settlements = settlements(budget);
                 var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                assertTrue(session.admit(MOTHER, HOME).isOk());
                var checkpointBudget = budget.child(65536);
                var ticket = session.prepareCheckpoint(checkpointBudget).ok().toOptional().orElseThrow()
                        .toOptional().orElseThrow();
                Files.createDirectory(file);
                Files.writeString(file.resolve("block"), "occupied");
                assertThrows(IOException.class, ticket::write);
                assertFalse(session.finishCheckpoint(ticket));
                assertEquals(0, checkpointBudget.reservedBytes());
                assertTrue(session.isDirty());
                Files.delete(file.resolve("block"));
                Files.delete(file);
                var retry = session.prepareCheckpoint(checkpointBudget).ok().toOptional().orElseThrow()
                        .toOptional().orElseThrow();
                retry.write();
                assertTrue(session.finishCheckpoint(retry));
                assertFalse(session.isDirty());
                assertEquals(0, checkpointBudget.reservedBytes());
                assertEquals(1, CitizenSpatialArchive.load(file).partitions().stream()
                        .mapToInt(partition -> partition.citizens().size()).sum());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void spatialFoundingSurveyAndUnplacementPreserveIdentityAndInvalidateOldRest() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("founding-spatial-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var outside = new BlockPoint(100, 64, 0);
                var west = new BlockPoint(-1, 64, 0);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(1))) {
                    assertEquals(new CitizenWorldContracts.PlacementReport(0, 0),
                            session.placeUnassigned(HOME, CENTER, p -> fail("No waiting residents"), 8));
                    assertThrows(IllegalArgumentException.class,
                            () -> session.placeUnassigned(HOME, CENTER, p -> fail("Invalid budget"), 0));
                    assertThrows(IllegalArgumentException.class, () -> session.unplace(MOTHER, 0));
                    assertEquals(CitizenPosition.Admission.NOT_CITIZEN,
                            session.unplace(MOTHER, 8).err().toOptional().orElseThrow());
                    for (int i = 0; i < 5; i++) {
                        assertTrue(session.admit(new UUID(0, 10 + i), HOME).isOk());
                    }
                    var first = new UUID(0, 10);
                    var before = session.projectionBatch(0, 1).candidates().getFirst();
                    assertTrue(session.projectionLocationCurrent(before));
                    assertFalse(session.projectionLocationCurrent(new WorldSpatialCitizenSession.ProjectionCandidate(
                            before.settlement(), new CitizenPosition.State(
                                    new CitizenPopulation.Identity(new UUID(9, 9), HOME), none()))));
                    assertTrue(session.checkpoint());
                    assertEquals(new CitizenWorldContracts.PlacementReport(0, 5),
                            session.placeUnassigned(HOME, outside, p -> fail("Outside territory"), 8));
                    assertFalse(session.isDirty());
                    assertEquals(new CitizenWorldContracts.PlacementReport(0, 5),
                            session.placeUnassigned(HOME, CENTER, p -> CitizenSpawnSearch.Observation.UNAVAILABLE, 8));
                    assertFalse(session.isDirty());
                    try (var pressure = new io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope(budget, backend)) {
                        pressure.allocateArena(Math.toIntExact(budget.availableBytes())).ok().toOptional().orElseThrow();
                        assertEquals(new CitizenWorldContracts.PlacementReport(0, 5),
                                session.placeUnassigned(HOME, CENTER, p -> CitizenSpawnSearch.Observation.CANDIDATE, 8));
                    }
                    assertFalse(session.isDirty());
                    assertTrue(session.placeRest(first, WORLD, new CitizenPosition.Rest(west, 0), 8)
                            .ok().toOptional().orElseThrow().migrationRefusal().isSome());
                    assertFalse(session.projectionLocationCurrent(before));
                    var old = session.projectionBatch(0, 1).candidates().getFirst();
                    assertTrue(session.projectionLocationCurrent(old));
                    var home = old.settlement();
                    var wrongDimension = new SettlementRegistry.Settlement(home.id(), home.founder(),
                            new NamespacedId("minecraft", "the_nether"), home.territory(), home.revision());
                    assertFalse(session.projectionLocationCurrent(new WorldSpatialCitizenSession.ProjectionCandidate(
                            wrongDimension, old.state())));
                    assertEquals(new CitizenWorldContracts.PlacementReport(4, 0),
                            session.placeUnassigned(HOME, CENTER, p -> {
                                assertNotEquals(west, p);
                                return CitizenSpawnSearch.Observation.CANDIDATE;
                            }, 8));
                    assertEquals(5, session.positionedCitizens(HOME).stream()
                            .map(row -> row.position().toOptional().orElseThrow()).distinct().count());
                    var removed = session.unplace(first, 8).ok().toOptional().orElseThrow();
                    assertTrue(removed.changed());
                    assertTrue(session.referenceFor(first).isSome());
                    assertTrue(session.rest(first).isNone());
                    assertFalse(session.projectionLocationCurrent(old));
                    assertTrue(session.projectionLocationCurrent(before));
                    assertEquals(Map.of(HOME, new CitizenWorldContracts.PopulationStatus(4, 1)),
                            session.placementBySettlement());
                    assertTrue(session.checkpoint());
                    assertFalse(session.unplace(first, 8).ok().toOptional().orElseThrow().changed());
                    assertFalse(session.isDirty());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(5, session.count());
                    assertEquals(1, session.placementBySettlement().get(HOME).waiting());
                    assertEquals(new CitizenWorldContracts.PlacementReport(1, 0),
                            session.placeUnassigned(HOME, CENTER, p -> CitizenSpawnSearch.Observation.CANDIDATE, 8));
                    assertEquals(5, session.positionedCitizens(HOME).stream()
                            .map(row -> row.position().toOptional().orElseThrow()).distinct().count());
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void occupiedCellIndexTracksCommittedRestAndAllOccupantsAcrossReload() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("occupied-index-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var west = new BlockPoint(-1, 64, 0);
                var east = new BlockPoint(0, 64, 0);
                var third = new UUID(0, 4);
                var fourth = new UUID(0, 5);
                var eastRest = new CitizenPosition.Rest(east, 0);
                var raisedEast = new CitizenPosition.Rest(east, 128);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(1))) {
                    for (var id : List.of(MOTHER, FATHER, third, fourth)) {
                        assertTrue(session.admit(id, HOME).isOk());
                    }
                    assertTrue(session.placeRest(MOTHER, WORLD, new CitizenPosition.Rest(west, 0), 8)
                            .ok().toOptional().orElseThrow().migrationRefusal().isSome());
                    // The trusted raw placement API permits overlapping imported positions.
                    assertTrue(session.placeRest(FATHER, WORLD, eastRest, 8).isOk());
                    assertTrue(session.placeRest(third, WORLD, eastRest, 8).isOk());
                    assertEquals(WorldSpatialCitizenSession.StepFailure.OCCUPIED,
                            session.step(MOTHER, WORLD, west, east, 8).err().toOptional().orElseThrow());
                    assertEquals(WorldSpatialCitizenSession.StepFailure.OCCUPIED,
                            session.recoverRest(third, WORLD, eastRest, raisedEast, 8).err().toOptional().orElseThrow());
                    assertTrue(session.unplace(FATHER, 8).ok().toOptional().orElseThrow().changed());
                    assertEquals(WorldSpatialCitizenSession.StepFailure.OCCUPIED,
                            session.step(MOTHER, WORLD, west, east, 8).err().toOptional().orElseThrow());
                    assertTrue(session.recoverRest(third, WORLD, eastRest, raisedEast, 8).isOk());
                    assertTrue(session.unplace(third, 8).ok().toOptional().orElseThrow().changed());
                    assertTrue(session.step(MOTHER, WORLD, west, east, 8).isOk());
                    assertTrue(session.placeRest(fourth, WORLD, new CitizenPosition.Rest(west, 0), 8).isOk());
                    assertTrue(session.checkpoint());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    // Rebuild lazily from actual positions, including unlocalized rows.
                    assertEquals(WorldSpatialCitizenSession.StepFailure.OCCUPIED,
                            session.step(fourth, WORLD, west, east, 8).err().toOptional().orElseThrow());
                    assertTrue(session.synchronize(MOTHER, 8).isOk());
                    assertEquals(WorldSpatialCitizenSession.StepFailure.OCCUPIED,
                            session.step(fourth, WORLD, west, east, 8).err().toOptional().orElseThrow());
                    assertTrue(session.unplace(MOTHER, 8).ok().toOptional().orElseThrow().changed());
                    assertTrue(session.step(fourth, WORLD, west, east, 8).isOk());
                    assertEquals(Map.of(HOME, new CitizenWorldContracts.PopulationStatus(1, 3)),
                            session.placementBySettlement());
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void foundingPlacementOnlyConsumesWaitingResidentsOfRequestedSettlement() throws IOException {
        var other = new UUID(0, 40);
        var otherCenter = new BlockPoint(240, 64, 0);
        var remoteFirst = new UUID(0, 5);
        var remoteSecond = new UUID(0, 6);
        var first = new UUID(0, 10);
        var second = new UUID(0, 11);
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var folder = Files.createDirectory(directory.resolve("local-founding-" + backend));
            try (var settlements = WorldSettlementSession.open(folder.resolve("settlements.lrzn"),
                    Map.of(WORLD, new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(400, 319, 100))),
                    2, budget)) {
                assertTrue(settlements.found(HOME, MOTHER, WORLD, CENTER).isOk());
                assertTrue(settlements.found(other, FATHER, WORLD, otherCenter).isOk());
                var file = folder.resolve("citizens.lrsp");
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.admit(remoteFirst, other).isOk());
                    assertTrue(session.admit(second, HOME).isOk());
                    assertTrue(session.admit(remoteSecond, other).isOk());
                    assertTrue(session.admit(first, HOME).isOk());
                    assertTrue(session.placeRest(remoteFirst, WORLD, new CitizenPosition.Rest(otherCenter, 0), 8).isOk());
                    assertEquals(new CitizenWorldContracts.PlacementReport(2, 0),
                            session.placeUnassigned(HOME, CENTER, point -> CitizenSpawnSearch.Observation.CANDIDATE, 8));
                    assertEquals(List.of(first, second), session.positionedCitizens(HOME).stream()
                            .map(row -> row.identity().citizen()).toList());
                    assertEquals(some(new CitizenPosition.Rest(otherCenter, 0)), session.rest(remoteFirst));
                    assertTrue(session.rest(remoteSecond).isNone());
                    assertEquals(new CitizenWorldContracts.PlacementReport(0, 0),
                            session.placeUnassigned(HOME, CENTER, point -> fail("No local waiting residents"), 8));
                    assertEquals(new CitizenWorldContracts.PlacementReport(1, 0),
                            session.placeUnassigned(other, otherCenter, point -> {
                                assertNotEquals(otherCenter, point);
                                return CitizenSpawnSearch.Observation.CANDIDATE;
                            }, 8));
                    assertTrue(session.checkpoint());
                }
                try (var restored = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(2, restored.positionedCitizens(HOME).size());
                    assertEquals(2, restored.positionedCitizens(other).size());
                    assertEquals(some(new CitizenPosition.Rest(otherCenter, 0)), restored.rest(remoteFirst));
                    assertFalse(restored.rest(remoteSecond).equals(restored.rest(remoteFirst)));
                    assertEquals(new CitizenWorldContracts.PlacementReport(0, 0),
                            restored.placeUnassigned(other, otherCenter, point -> fail("No local waiting residents"), 8));
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void occupancyBudgetRefusalFallsBackAndRebuildsAfterPressure() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("occupancy-budget-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var west = new BlockPoint(-1, 64, 0);
                var east = new BlockPoint(0, 64, 0);
                var south = new BlockPoint(0, 64, 1);
                var third = new UUID(0, 4);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(1))) {
                    for (var id : List.of(MOTHER, FATHER, third)) assertTrue(session.admit(id, HOME).isOk());
                    assertTrue(session.placeRest(MOTHER, WORLD, new CitizenPosition.Rest(west, 0), 8).isOk());
                    assertTrue(session.placeRest(FATHER, WORLD, new CitizenPosition.Rest(east, 0), 8).isOk());
                    assertTrue(session.checkpoint());
                    assertEquals(0, session.occupancyReservedBytes());
                    session.releaseOccupancyIndex();
                    assertFalse(session.transportCellFree(HOME, MOTHER, west));
                    assertEquals(0, session.occupancyReservedBytes());
                    try (var pressure = new io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope(budget, backend)) {
                        pressure.allocateArena(Math.toIntExact(budget.availableBytes())).ok().toOptional().orElseThrow();
                        assertFalse(session.prepareTransportOccupancy());
                        assertFalse(session.transportCellFree(HOME, third, south));
                        assertEquals(WorldSpatialCitizenSession.StepFailure.OCCUPIED,
                                session.step(MOTHER, WORLD, west, east, 8).err().toOptional().orElseThrow());
                        assertEquals(0, session.occupancyReservedBytes());
                        assertFalse(session.isDirty());
                        assertTrue(session.step(FATHER, WORLD, east, south, 8).isOk());
                        assertTrue(session.step(MOTHER, WORLD, west, east, 8).isOk());
                        assertEquals(0, session.occupancyReservedBytes());
                        assertEquals(new CitizenWorldContracts.PlacementReport(0, 1),
                                session.placeUnassigned(HOME, CENTER, point -> {
                                    assertNotEquals(east, point);
                                    assertNotEquals(south, point);
                                    return CitizenSpawnSearch.Observation.BLOCKED;
                                }, 8));
                        assertEquals(0, session.occupancyReservedBytes());
                    }
                    assertTrue(session.checkpoint());
                    long before = budget.reservedBytes();
                    assertTrue(session.prepareTransportOccupancy());
                    long withOccupancy = budget.reservedBytes();
                    assertTrue(session.transportCellFree(HOME, MOTHER, east));
                    assertFalse(session.transportCellFree(HOME, FATHER, east));
                    assertTrue(session.transportCellFree(HOME, third, west));
                    assertEquals(withOccupancy, budget.reservedBytes());
                    assertEquals(WorldSpatialCitizenSession.StepFailure.OCCUPIED,
                            session.step(MOTHER, WORLD, east, south, 8).err().toOptional().orElseThrow());
                    long cache = session.occupancyReservedBytes();
                    assertTrue(cache > 0);
                    assertEquals(before + cache, budget.reservedBytes());
                    assertFalse(session.isDirty());
                    session.releaseOccupancyIndex();
                    assertEquals(before, budget.reservedBytes());
                    assertEquals(0, session.occupancyReservedBytes());
                    assertFalse(session.isDirty());
                    assertTrue(session.step(MOTHER, WORLD, east, west, 8).isOk());
                    assertTrue(session.occupancyReservedBytes() > 0);
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(0, session.occupancyReservedBytes());
                    assertTrue(session.step(MOTHER, WORLD, west, east, 8).isOk());
                    assertEquals(WorldSpatialCitizenSession.StepFailure.OCCUPIED,
                            session.step(FATHER, WORLD, south, east, 8).err().toOptional().orElseThrow());
                    assertTrue(session.occupancyReservedBytes() > 0);
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void runtimeStartupRejectsObsoleteOnlyWorldAndRestoresPopulationBeyondSingleStoreLimit() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(WorldSpatialCitizenSession.RUNTIME_MEMORY_BYTES + (1 << 20));
            var root = Files.createDirectory(directory.resolve("runtime-" + backend));
            var obsolete = root.resolve("livingrealms-citizens.lrct");
            var current = root.resolve("livingrealms-citizens.lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                Files.writeString(obsolete, "old world archive");
                assertThrows(IOException.class, () -> WorldSpatialCitizenSession.openRuntime(root, settlements,
                        budget, backend));
                assertTrue(Files.exists(obsolete));
                assertFalse(Files.exists(current));
                assertEquals(baseline, budget.reservedBytes());
                Files.delete(obsolete);
                var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                CitizenBirthEvent event;
                try (var session = WorldSpatialCitizenSession.openRuntime(root, settlements, budget, backend)) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    for (int i = 0; i < 260; i++) {
                        assertTrue(session.admit(new UUID(3, i), HOME).isOk());
                    }
                    assertEquals(264, session.countFor(HOME));
                    assertEquals(0, session.countFor(new UUID(9, 9)));
                    assertTrue(session.partitionCount() > 1);
                    assertEquals(CitizenFamilySnapshot.Parentage.UNRECORDED,
                            session.family(HOME, mother).toOptional().orElseThrow().parentage());
                    assertTrue(session.family(new UUID(9, 9), mother).isNone());
                    event = session.scheduleBirth(123, mother, father, true).ok().toOptional().orElseThrow();
                    assertEquals(1, session.pendingBirthsFor(HOME));
                    assertEquals(0, session.pendingBirthsFor(new UUID(9, 9)));
                    var staging = budget.child(WorldSpatialCitizenSession.runtimeCheckpointMemoryBytes());
                    var checkpoint = session.prepareCheckpoint(staging).ok().toOptional().orElseThrow()
                            .toOptional().orElseThrow();
                    checkpoint.write();
                    assertTrue(session.finishCheckpoint(checkpoint));
                    assertEquals(0, staging.reservedBytes());
                    assertTrue(Files.exists(current));
                }
                assertEquals(baseline, budget.reservedBytes());
                // A current archive remains authoritative even if an old file is still present.
                Files.writeString(obsolete, "retained obsolete archive");
                try (var session = WorldSpatialCitizenSession.openRuntime(root, settlements, budget, backend)) {
                    assertEquals(264, session.countFor(HOME));
                    assertEquals(1, session.pendingBirthsFor(HOME));
                    var report = session.simulateDay(123, event.dueDay(), 1, 0,
                            id -> new CitizenWorldContracts.ResourceObservation(true, 10000, 300),
                            (a, b) -> fail("Pairing disabled"));
                    assertEquals(1, report.births().completed());
                    assertEquals(265, session.countFor(HOME));
                    assertEquals(0, session.pendingBirthsFor(HOME));
                    var child = session.family(HOME, event.id()).toOptional().orElseThrow();
                    assertEquals(some(mother), child.mother());
                    assertEquals(some(father), child.father());
                    assertEquals(some(new CitizenLineage.Parents(mother, father)), session.lineage(event.id()));
                    assertEquals(some(new CitizenLineage.Founder()), session.lineage(mother));
                    assertTrue(session.lineage(new UUID(9, 10)).isNone());
                    assertEquals(1, session.family(HOME, mother).toOptional().orElseThrow().knownChildren());
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
                assertEquals("retained obsolete archive", Files.readString(obsolete));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void boundedMaintenanceRetriesPendingRoutingAndReclaimsEmptyStoresWithoutMovingRest() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("maintenance-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var west = new CitizenPosition.Rest(new BlockPoint(-1, 64, 0), 512);
                var east = new CitizenPosition.Rest(CENTER, 0);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(1))) {
                    assertTrue(session.admit(MOTHER, HOME).isOk());
                    assertTrue(session.placeRest(MOTHER, WORLD, west, 8).ok().toOptional().orElseThrow()
                            .migrationRefusal().isSome());
                    var batch = session.projectionBatch(0, 1);
                    assertTrue(session.checkpoint());
                    assertThrows(IllegalArgumentException.class, () -> session.maintainSpatial(batch, 0, 1));
                    assertThrows(IllegalArgumentException.class, () -> session.maintainSpatial(batch, 8, -1));
                    var refused = session.maintainSpatial(batch, 8, 1);
                    assertEquals(new WorldSpatialCitizenSession.MaintenanceReport(1, 0, 1, 0), refused);
                    assertFalse(refused.changed());
                    assertFalse(session.isDirty());
                    assertEquals(some(west), session.rest(MOTHER));
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(2))) {
                    var before = session.referenceFor(MOTHER).toOptional().orElseThrow();
                    var batch = session.projectionBatch(0, 1);
                    var moved = session.maintainSpatial(batch, 8, 1);
                    assertEquals(new WorldSpatialCitizenSession.MaintenanceReport(1, 1, 0, 0), moved);
                    assertTrue(moved.changed());
                    assertNotEquals(before, session.referenceFor(MOTHER).toOptional().orElseThrow());
                    assertEquals(some(west), session.rest(MOTHER));
                    assertEquals(2, session.partitionCount());
                    assertTrue(session.checkpoint());
                    var reclaimed = session.maintainSpatial(batch, 8, 1);
                    assertEquals(new WorldSpatialCitizenSession.MaintenanceReport(1, 0, 0, 1), reclaimed);
                    assertTrue(reclaimed.changed());
                    assertEquals(1, session.partitionCount());
                    assertTrue(session.checkpoint());
                    var unchanged = session.maintainSpatial(batch, 8, 1);
                    assertEquals(new WorldSpatialCitizenSession.MaintenanceReport(1, 0, 0, 0), unchanged);
                    assertFalse(unchanged.changed());
                    assertFalse(session.isDirty());
                    assertTrue(session.placeRest(MOTHER, WORLD, east, 8).isOk());
                    assertEquals(0, session.maintainSpatial(batch, 8, 0).inspected());
                    assertEquals(some(east), session.rest(MOTHER));
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(2))) {
                    assertEquals(some(east), session.rest(MOTHER));
                    assertEquals(1, session.count());
                    var report = session.maintainSpatial(session.projectionBatch(0, 1), 8, 1);
                    assertEquals(0, report.refused());
                    assertTrue(session.checkpoint() || !session.isDirty());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void restoreRejectsChangedGeometryAndCombinedAdmissionOvercommitWithoutLeakingMemory() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("restore-limits-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var wide = config(2);
                var otherGeometry = new WorldSpatialCitizenSession.Configuration(2, 32, 8,
                        wide.storage(), wide.routing());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, wide)) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    for (int i = 0; i < 3; i++) assertTrue(session.admit(new UUID(5, i), HOME).isOk());
                    for (int i = 0; i < 2; i++) {
                        assertTrue(session.scheduleBirth(42, CitizenWorldContracts.initialIdentity(HOME, i),
                                CitizenWorldContracts.initialIdentity(HOME, i + 2), true).isOk());
                    }
                    assertEquals(7, session.count());
                    assertEquals(2, session.pendingBirths());
                    assertEquals(1, session.partitionCount());
                    assertTrue(session.checkpoint());
                }
                assertEquals(baseline, budget.reservedBytes());
                byte[] original = Files.readAllBytes(file);
                assertThrows(IOException.class, () -> WorldSpatialCitizenSession.open(file, settlements,
                        budget, backend, otherGeometry));
                assertEquals(baseline, budget.reservedBytes());
                assertThrows(IOException.class, () -> WorldSpatialCitizenSession.open(file, settlements,
                        budget, backend, config(1)));
                assertEquals(baseline, budget.reservedBytes());
                assertArrayEquals(original, Files.readAllBytes(file));
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, wide)) {
                    assertEquals(7, session.count());
                    assertEquals(2, session.pendingBirths());
                    assertFalse(session.isDirty());
                    assertEquals(7, session.availableAdmissionSlots());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void upperTerraceFoundingSurveyVisitsEachCellOnceAndRestoresExactRest() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var memory = new MemoryBudget(1 << 20);
            var file = directory.resolve("upper-terrace-" + backend + ".lrsp");
            var terrace = java.util.Set.of(new BlockPoint(3, 66, -1), new BlockPoint(3, 66, 0),
                    new BlockPoint(3, 66, 1), new BlockPoint(3, 66, 2));
            try (var settlements = settlements(memory)) {
                long baseline = memory.reservedBytes();
                try (var session = WorldSpatialCitizenSession.open(file, settlements, memory, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    var visits = new java.util.HashSet<BlockPoint>();
                    assertEquals(new CitizenWorldContracts.PlacementReport(4, 0),
                            session.placeUnassigned(HOME, CENTER, point -> {
                                assertTrue(visits.add(point));
                                return terrace.contains(point) ? CitizenSpawnSearch.Observation.CANDIDATE
                                        : CitizenSpawnSearch.Observation.BLOCKED;
                            }, 8));
                    assertEquals(terrace, session.positionedCitizens(HOME).stream()
                            .map(state -> state.position().toOptional().orElseThrow())
                            .collect(java.util.stream.Collectors.toSet()));
                    assertTrue(visits.size() <= CitizenSpawnSearch.MAX_FOUNDING_PROBES);
                    assertTrue(session.checkpoint());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, memory, backend, config(8))) {
                    assertEquals(terrace, session.positionedCitizens(HOME).stream()
                            .map(state -> state.position().toOptional().orElseThrow())
                            .collect(java.util.stream.Collectors.toSet()));
                    assertEquals(new CitizenWorldContracts.PlacementReport(0, 0),
                            session.placeUnassigned(HOME, CENTER, point -> fail("Already placed"), 8));
                    assertFalse(session.isDirty());
                }
                assertEquals(baseline, memory.reservedBytes());
            }
            assertEquals(0, memory.reservedBytes());
        }
    }

    @Test
    void futureOnlyBirthInspectionsRetainDemographicCacheUntilDueRange() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("future-birth-cache-" + backend + ".lrsp");
            try (var settlements = settlements(budget);
                 var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                assertTrue(session.ensureInitialCrew(HOME).isOk());
                var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                var second = CitizenWorldContracts.initialIdentity(HOME, 1);
                var other = CitizenWorldContracts.initialIdentity(HOME, 3);
                var first = session.scheduleBirth(42, mother, father, true).ok().toOptional().orElseThrow();
                assertEquals(1, session.advanceDemography(42, 1, 1, id -> fail("Future event")).inspected());
                assertTrue(session.scheduleBirth(42, second, other, true).isOk());
                assertTrue(session.householdAllows(mother, father));
                long cache = session.demographicSnapshotReservedBytes();
                assertTrue(cache > 0);
                assertEquals(1, session.advanceDemography(42, first.dueDay() - 1, 1,
                        id -> fail("Future event")).inspected());
                assertEquals(cache, session.demographicSnapshotReservedBytes());
                // Cursor now points to the second event, due one day later.
                var report = session.simulateDay(42, first.dueDay(), 1, 0,
                        id -> fail("Future event"), (a, b) -> fail("Pairing disabled"));
                assertEquals(1, report.births().inspected());
                assertEquals(0, report.births().completed());
                assertEquals(cache, session.demographicSnapshotReservedBytes());
                assertEquals(1, session.advanceDemography(42, first.dueDay(), 1, id -> true).completed());
                assertEquals(0, session.demographicSnapshotReservedBytes());
                assertEquals(5, session.count());
                assertEquals(1, session.pendingBirths());
                assertTrue(session.householdAllows(mother, father));
                assertTrue(session.demographicSnapshotReservedBytes() > 0);
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void householdIndexAppendMatchesRebuildForConflictingPendingEvidence() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("household-append-" + backend + ".lrsp");
            try (var settlements = settlements(budget);
                 var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                assertTrue(session.ensureInitialCrew(HOME).isOk());
                var first = CitizenWorldContracts.initialIdentity(HOME, 0);
                var second = CitizenWorldContracts.initialIdentity(HOME, 1);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                var other = CitizenWorldContracts.initialIdentity(HOME, 3);
                var ids = List.of(first, second, father, other);
                assertTrue(session.householdAllows(first, father));
                long cache = session.demographicSnapshotReservedBytes();
                assertTrue(cache > 0);
                var event = CitizenBirthEvent.schedule(HOME, first, father, 0);
                assertTrue(session.schedule(event).isOk());
                assertTrue(session.householdAllows(first, father));
                assertFalse(session.householdAllows(first, other));
                assertTrue(session.schedule(event).isErr());
                assertTrue(session.householdAllows(first, father));
                assertTrue(session.schedule(CitizenBirthEvent.schedule(HOME, second, father, 0)).isOk());
                var incremental = new java.util.ArrayList<Boolean>();
                for (var a : ids) for (var b : ids) incremental.add(session.householdAllows(a, b));
                assertFalse(session.householdAllows(first, father));
                assertFalse(session.householdAllows(second, other));
                assertEquals(cache, session.demographicSnapshotReservedBytes());
                session.releaseDemographicSnapshot();
                var rebuilt = new java.util.ArrayList<Boolean>();
                for (var a : ids) for (var b : ids) rebuilt.add(session.householdAllows(a, b));
                assertEquals(incremental, rebuilt);
                assertEquals(2, session.pendingBirths());
                // Future-event inspection rotates the ring without changing
                // evidence. Rebuilding in that order must agree as well.
                assertEquals(0, session.advanceDemography(42, 0, 1, id -> fail("Not due")).completed());
                var rotated = new java.util.ArrayList<Boolean>();
                for (var a : ids) for (var b : ids) rotated.add(session.householdAllows(a, b));
                assertEquals(incremental, rotated);
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void householdFactsRefreshOnScheduleCancellationAndDelivery() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("household-facts-" + backend + ".lrsp");
            try (var settlements = settlements(budget);
                 var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                assertTrue(session.ensureInitialCrew(HOME).isOk());
                var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                var otherFather = CitizenWorldContracts.initialIdentity(HOME, 3);
                assertTrue(session.householdAllows(mother, otherFather));
                long cached = budget.reservedBytes();
                assertTrue(session.householdAllows(mother, father));
                assertEquals(cached, budget.reservedBytes());
                // Reversed parents are accepted by the trusted queue, but
                // cancelled by the biological check during delivery.
                var invalid = CitizenBirthEvent.schedule(HOME, father, mother, 0);
                assertTrue(session.schedule(invalid).isOk());
                assertFalse(session.householdAllows(mother, otherFather));
                assertTrue(session.householdAllows(mother, father));
                assertEquals(cached, budget.reservedBytes());
                assertEquals(1, session.advanceDemography(42, invalid.dueDay(), 1, id -> true).cancelled());
                assertTrue(session.householdAllows(mother, otherFather));
                assertEquals(1, session.planFamilies(42, 4,
                        (a, b) -> a.equals(mother) && b.equals(father), id -> true).scheduled());
                assertFalse(session.householdAllows(mother, otherFather));
                assertTrue(session.checkpoint());
                var valid = CitizenSpatialArchive.load(file).births().getFirst();
                assertEquals(1, session.advanceDemography(42, valid.dueDay(), 1, id -> true).completed());
                assertFalse(session.householdAllows(mother, otherFather));
                assertTrue(session.householdAllows(mother, father));
                assertTrue(session.checkpoint());
                long before = budget.reservedBytes();
                long reserved = session.demographicSnapshotReservedBytes();
                session.releaseDemographicSnapshot();
                assertEquals(before - reserved, budget.reservedBytes());
                assertFalse(session.isDirty());
                assertFalse(session.householdAllows(mother, otherFather));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void demographicSnapshotReusesImmutableFactsAndRefreshesAfterPopulationChanges() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("demography-cache-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.admit(mother, HOME).isOk());
                    assertTrue(session.householdAllows(mother, father));
                    assertTrue(session.demographicSnapshotReservedBytes() > 0);
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    assertEquals(0, session.demographicSnapshotReservedBytes());
                    assertTrue(session.checkpoint());
                    var denied = new WorldSpatialCitizenSession.PairingReport(4, 0);
                    assertEquals(denied, session.planFamilies(42, 4, (a, b) -> false, id -> true));
                    long cached = session.demographicSnapshotReservedBytes();
                    assertTrue(cached > 0);
                    long withCache = budget.reservedBytes();
                    assertEquals(denied, session.planFamilies(42, 4, (a, b) -> false, id -> true));
                    assertEquals(withCache, budget.reservedBytes());
                    assertFalse(session.isDirty());
                    assertTrue(session.placeRest(mother, WORLD,
                            new CitizenPosition.Rest(new BlockPoint(-1, 64, 0), 512), 8).isOk());
                    assertEquals(cached, session.demographicSnapshotReservedBytes());
                    session.advanceDemography(42, 1, 0, id -> true);
                    assertEquals(cached, session.demographicSnapshotReservedBytes());
                    assertEquals(denied, session.planFamilies(42, 4, (a, b) -> false, id -> true));
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    assertEquals(cached, session.demographicSnapshotReservedBytes());
                    assertTrue(session.admit(MOTHER, HOME).isOk());
                    assertEquals(0, session.demographicSnapshotReservedBytes());
                    assertEquals(denied, session.planFamilies(42, 4, (a, b) -> false, id -> true));
                    var event = session.scheduleBirth(42, mother, father, true).ok().toOptional().orElseThrow();
                    assertTrue(session.householdAllows(mother, father));
                    assertEquals(1, session.advanceDemography(42, event.dueDay(), 1, id -> true).completed());
                    assertEquals(0, session.demographicSnapshotReservedBytes());
                    assertTrue(session.householdAllows(mother, father));
                    assertTrue(session.checkpoint());
                    long before = budget.reservedBytes();
                    long reservation = session.demographicSnapshotReservedBytes();
                    session.releaseDemographicSnapshot();
                    assertEquals(before - reservation, budget.reservedBytes());
                    assertFalse(session.isDirty());
                    try (var pressure = new io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope(budget, backend)) {
                        pressure.allocateArena(Math.toIntExact(budget.availableBytes())).ok().toOptional().orElseThrow();
                        assertTrue(session.householdAllows(mother, father));
                        assertEquals(0, session.demographicSnapshotReservedBytes());
                        assertFalse(session.isDirty());
                    }
                    assertTrue(session.householdAllows(mother, father));
                    assertTrue(session.demographicSnapshotReservedBytes() > 0);
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(0, session.demographicSnapshotReservedBytes());
                    assertTrue(session.householdAllows(mother, father));
                    assertTrue(session.demographicSnapshotReservedBytes() > 0);
                    assertFalse(session.isDirty());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void interruptedBirthPassDoesNotReuseTheOldTransportPopulation() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("interrupted-births-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                var otherMother = CitizenWorldContracts.initialIdentity(HOME, 1);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                var otherFather = CitizenWorldContracts.initialIdentity(HOME, 3);
                CitizenBirthEvent remaining;
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    var completed = session.scheduleBirth(42, mother, father, true).ok().toOptional().orElseThrow();
                    remaining = session.scheduleBirth(42, otherMother, otherFather, true).ok().toOptional().orElseThrow();
                    int oldCount = session.projectionBatch(0, 8).candidates().size();
                    assertEquals(4, oldCount);
                    assertTrue(session.transportCandidate(0, oldCount).isPresent());
                    int[] observations = {0};
                    var refusal = new IllegalStateException("resource observer interrupted");
                    assertSame(refusal, assertThrows(IllegalStateException.class, () -> session.advanceDemography(
                            42, Math.max(completed.dueDay(), remaining.dueDay()), 2, settlement -> {
                                assertEquals(HOME, settlement);
                                if (++observations[0] == 2) {
                                    // Between deliveries, the old projection count and
                                    // demographic rows are stale even before finally runs.
                                    assertTrue(session.transportCandidate(0, oldCount).isEmpty());
                                    assertEquals(1, session.agePopulationBySettlement().get(HOME).infants());
                                    assertEquals(5, session.projectionBatch(0, 8).candidates().size());
                                    throw refusal;
                                }
                                // A read-only observer can rebuild derived facts after the
                                // pass invalidates them, before the first child is committed.
                                assertEquals(0, session.agePopulationBySettlement().get(HOME).infants());
                                assertTrue(session.demographicSnapshotReservedBytes() > 0);
                                return true;
                            })));
                    assertEquals(5, session.count());
                    assertEquals(1, session.pendingBirths());
                    // The exception must release both derived reservations
                    // immediately, before any consumer requests a fresh view.
                    assertEquals(0, session.projectionOrderReservedBytes());
                    assertEquals(0, session.demographicSnapshotReservedBytes());
                    assertEquals(1, session.agePopulationBySettlement().get(HOME).infants());
                    assertTrue(session.transportCandidate(0, oldCount).isEmpty());
                    var fresh = session.projectionBatch(0, 8).candidates();
                    assertEquals(5, fresh.size());
                    assertTrue(fresh.stream().anyMatch(row -> row.state().identity().citizen().equals(completed.id())));
                    assertTrue(session.transportCandidate(0, fresh.size()).isPresent());
                    assertTrue(session.checkpoint());
                }
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(1, session.advanceDemography(42, session.day(), 2, settlement -> true).completed());
                    assertEquals(6, session.count());
                    assertEquals(0, session.pendingBirths());
                    assertTrue(session.residentIds(HOME).contains(remaining.id()));
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void interruptedCancellationRefreshesHouseholdFactsEvenWithoutPopulationGrowth() throws IOException {
        for (var backend : MemoryBackend.values()) {
            for (boolean readBeforeSchedule : new boolean[] {false, true}) {
                var budget = new MemoryBudget(1 << 20);
                var file = directory.resolve("interrupted-cancellation-" + backend + "-" + readBeforeSchedule + ".lrsp");
                try (var settlements = settlements(budget)) {
                    long baseline = budget.reservedBytes();
                    var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                    var otherMother = CitizenWorldContracts.initialIdentity(HOME, 1);
                    var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                    var otherFather = CitizenWorldContracts.initialIdentity(HOME, 3);
                    var invalid = CitizenBirthEvent.schedule(HOME, father, mother, 0);
                    var remaining = CitizenBirthEvent.schedule(HOME, otherMother, father, 0);
                    CitizenBirthEvent next;
                    try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                        assertTrue(session.ensureInitialCrew(HOME).isOk());
                        assertTrue(session.schedule(invalid).isOk());
                        assertTrue(session.schedule(remaining).isOk());
                        assertTrue(session.checkpoint());
                        var interrupted = new IllegalStateException("resource observer interrupted");
                        int[] reads = {0};
                        assertSame(interrupted, assertThrows(IllegalStateException.class, () ->
                                session.advanceDemography(42, remaining.dueDay(), 2, id -> {
                                    assertEquals(HOME, id);
                                    if (++reads[0] == 2) {
                                        // The first event has already been cancelled, but
                                        // resident membership has not changed.
                                        assertTrue(session.householdAllows(otherMother, father));
                                        throw interrupted;
                                    }
                                    assertFalse(session.householdAllows(otherMother, father));
                                    assertTrue(session.demographicSnapshotReservedBytes() > 0);
                                    return true;
                                })));
                        assertEquals(4, session.count());
                        assertEquals(1, session.pendingBirths());
                        assertTrue(session.isDirty());
                        if (readBeforeSchedule) {
                            assertTrue(session.householdAllows(otherMother, father));
                            assertTrue(session.householdAllows(mother, otherFather));
                        }
                        next = CitizenBirthEvent.schedule(HOME, mother, otherFather, session.day());
                        assertTrue(session.schedule(next).isOk());
                        assertTrue(session.householdAllows(otherMother, father));
                        assertTrue(session.householdAllows(mother, otherFather));
                        assertFalse(session.householdAllows(mother, father));
                        assertEquals(2, session.pendingBirths());
                        assertTrue(session.checkpoint());
                        var saved = CitizenSpatialArchive.load(file).births();
                        assertEquals(java.util.Set.of(remaining, next), new java.util.HashSet<>(saved));
                    }
                    assertEquals(baseline, budget.reservedBytes());
                    try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                        assertTrue(session.householdAllows(otherMother, father));
                        assertTrue(session.householdAllows(mother, otherFather));
                        assertEquals(2, session.pendingBirths());
                        assertEquals(2, session.advanceDemography(42, next.dueDay(), 2, id -> true).completed());
                        assertEquals(6, session.count());
                        assertEquals(0, session.pendingBirths());
                        assertTrue(session.referenceFor(invalid.id()).isNone());
                        assertTrue(session.residentIds(HOME).containsAll(List.of(remaining.id(), next.id())));
                        assertTrue(session.checkpoint());
                    }
                    assertEquals(baseline, budget.reservedBytes());
                }
                assertEquals(0, budget.reservedBytes());
            }
        }
    }

    @Test
    void projectionOrderSurvivesRelocationAndRefreshesOnBirthAdmissionAndMemoryPressure() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var file = directory.resolve("projection-order-" + backend + ".lrsp");
            try (var settlements = settlements(budget)) {
                long baseline = budget.reservedBytes();
                var mother = CitizenWorldContracts.initialIdentity(HOME, 0);
                var father = CitizenWorldContracts.initialIdentity(HOME, 2);
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertTrue(session.ensureInitialCrew(HOME).isOk());
                    assertTrue(session.checkpoint());
                    assertEquals(0, session.projectionOrderReservedBytes());
                    var batch = session.projectionBatch(0, 4);
                    long cached = session.projectionOrderReservedBytes();
                    assertTrue(cached > 0);
                    var ids = batch.candidates().stream().map(c -> c.state().identity().citizen()).toList();
                    assertEquals(ids.stream().sorted().toList(), ids);
                    assertFalse(session.isDirty());
                    var west = new CitizenPosition.Rest(new BlockPoint(-1, 64, 0), 512);
                    assertTrue(session.placeRest(mother, WORLD, west, 8).isOk());
                    assertEquals(cached, session.projectionOrderReservedBytes());
                    var refreshed = session.projectionBatch(0, 4);
                    assertEquals(ids, refreshed.candidates().stream().map(c -> c.state().identity().citizen()).toList());
                    assertEquals(some(west), refreshed.candidates().stream()
                            .filter(c -> c.state().identity().citizen().equals(mother)).findFirst().orElseThrow().state().rest());
                    assertEquals(cached, session.projectionOrderReservedBytes());
                    assertTrue(session.admit(MOTHER, HOME).isOk());
                    assertEquals(0, session.projectionOrderReservedBytes());
                    assertEquals(5, session.projectionBatch(0, 10).candidates().size());
                    var event = session.scheduleBirth(42, mother, father, true).ok().toOptional().orElseThrow();
                    assertEquals(1, session.advanceDemography(42, event.dueDay(), 1, ignored -> true).completed());
                    assertEquals(0, session.projectionOrderReservedBytes());
                    var after = session.projectionBatch(0, 10);
                    assertEquals(6, after.candidates().size());
                    assertTrue(after.candidates().stream().anyMatch(c -> c.state().identity().citizen().equals(event.id())));
                    assertTrue(session.checkpoint());
                    long withCache = budget.reservedBytes();
                    long cache = session.projectionOrderReservedBytes();
                    session.releaseProjectionOrder();
                    assertEquals(withCache - cache, budget.reservedBytes());
                    assertFalse(session.isDirty());
                    try (var pressure = new io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope(budget, backend)) {
                        pressure.allocateArena(Math.toIntExact(budget.availableBytes())).ok().toOptional().orElseThrow();
                        assertEquals(after, session.projectionBatch(0, 10));
                        assertEquals(0, session.projectionOrderReservedBytes());
                        assertFalse(session.isDirty());
                    }
                    assertEquals(after, session.projectionBatch(0, 10));
                    assertTrue(session.projectionOrderReservedBytes() > 0);
                    assertFalse(session.isDirty());
                }
                assertEquals(baseline, budget.reservedBytes());
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(0, session.projectionOrderReservedBytes());
                    assertEquals(6, session.projectionBatch(0, 10).candidates().size());
                    assertTrue(session.projectionOrderReservedBytes() > 0);
                    assertFalse(session.isDirty());
                }
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
