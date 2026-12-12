package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenAppearance;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenArchiveFile;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLineageStorage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLineage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeStorage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenGenomeStorage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenGenetics;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPopulation;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;

final class WorldCitizenCrewTest {

    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final UUID FIRST = new UUID(7, 11);
    private static final UUID SECOND = new UUID(13, 17);
    private static final UUID OWNER = new UUID(19, 23);
    private static final UUID UNKNOWN = new UUID(29, 31);
    private static final Cuboid WORLD_BOUNDS = new Cuboid(new BlockPoint(-224, -64, -224),
            new BlockPoint(223, 319, 223));

    @TempDir
    Path directory;

    private static MemoryBudget memory() {
        return new MemoryBudget(SettlementRegistry.memoryBytes(2) + WorldCitizenSession.ARENA_BYTES);
    }

    private WorldSettlementSession settlements(MemoryBudget budget) throws IOException {
        var world = WorldSettlementSession.open(directory.resolve("settlements.lrzn"), Map.of(WORLD, WORLD_BOUNDS), 2, budget);
        assertTrue(world.found(FIRST, OWNER, WORLD, new BlockPoint(0, 64, 0)).isOk());
        assertTrue(world.found(SECOND, OWNER, WORLD, new BlockPoint(144, 64, 0)).isOk());
        return world;
    }

    @Test
    void foundersFillExactRemainingCapacityAndKeepTheirDeterministicGenomes() throws IOException {
        var memory = memory();
        try (var settlements = settlements(memory);
                var citizens = WorldCitizenSession.open(directory.resolve("exact-crew.lrct"),
                        settlements, memory, MemoryBackend.HEAP)) {
            for (int i = 0; i < WorldCitizenSession.CAPACITY - CitizenWorldContracts.INITIAL_CREW; i++) {
                assertTrue(citizens.admit(new UUID(11, i), SECOND).isOk());
            }
            assertTrue(citizens.ensureInitialCrew(FIRST).isOkAnd(n -> n == CitizenWorldContracts.INITIAL_CREW));
            assertEquals(WorldCitizenSession.CAPACITY, citizens.count());
            long seed = FIRST.getMostSignificantBits() ^ FIRST.getLeastSignificantBits();
            for (int i = 0; i < CitizenWorldContracts.INITIAL_CREW; i++) {
                var id = CitizenWorldContracts.initialIdentity(FIRST, i);
                var founderLife = CitizenLifeProfile.founder(id, i, 0);
                assertTrue(citizens.appearance(id).isSomeAnd(appearance ->
                        appearance.equals(CitizenAppearance.derive(CitizenGenetics.founder(seed, id), founderLife, 0))));
            }
            assertTrue(citizens.ensureInitialCrew(FIRST).isOk());
            assertEquals(WorldCitizenSession.CAPACITY, citizens.count());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void initialCrewIsIdempotentAcrossPartialAdmissionAndReload() throws IOException {
        var memory = memory();
        var path = directory.resolve("citizens.lrct");
        try (var settlements = settlements(memory)) {
            try (var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.HEAP)) {
                assertTrue(citizens.ensureInitialCrew(UNKNOWN).isErrAnd(CitizenPopulation.Admission.UNKNOWN_SETTLEMENT::equals));
                assertThrows(NullPointerException.class, () -> citizens.ensureInitialCrew(null));
                assertThrows(NullPointerException.class, () -> citizens.countFor(null));
                assertEquals(0, citizens.countFor(FIRST));
                assertEquals(Map.of(), citizens.populationBySettlement());
                var partial = CitizenWorldContracts.initialIdentity(FIRST, 1);
                assertTrue(citizens.admit(partial, FIRST).isOk());
                assertEquals(CitizenWorldContracts.INITIAL_CREW, citizens.ensureInitialCrew(FIRST).ok().toOptional().orElseThrow());
                assertEquals(CitizenWorldContracts.INITIAL_CREW, citizens.ensureInitialCrew(FIRST).ok().toOptional().orElseThrow());
                assertEquals(CitizenWorldContracts.INITIAL_CREW, citizens.ensureInitialCrew(SECOND).ok().toOptional().orElseThrow());
                assertEquals(2 * CitizenWorldContracts.INITIAL_CREW, citizens.count());
                assertEquals(CitizenWorldContracts.INITIAL_CREW, citizens.countFor(FIRST));
                assertEquals(CitizenWorldContracts.INITIAL_CREW, citizens.countFor(SECOND));
                assertEquals(Map.of(FIRST, CitizenWorldContracts.INITIAL_CREW, SECOND, CitizenWorldContracts.INITIAL_CREW),
                        citizens.populationBySettlement());
                var staging = new MemoryBudget(WorldCitizenSession.checkpointMemoryBytes());
                try (var snapshot = citizens.prepareCheckpoint(staging).ok().toOptional().orElseThrow().toOptional().orElseThrow()) {
                    snapshot.write();
                    assertEquals(2 * CitizenWorldContracts.INITIAL_CREW, CitizenArchiveFile.load(path).size());
                    assertTrue(CitizenArchiveFile.load(path).stream().allMatch(state -> state.genome().isSome()));
                }
                assertEquals(0, staging.reservedBytes());
            }
            try (var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.NATIVE)) {
                assertFalse(citizens.isDirty());
                assertTrue(citizens.ensureInitialCrew(FIRST).isOk());
                assertTrue(citizens.ensureInitialCrew(SECOND).isOk());
                assertFalse(citizens.isDirty());
                assertEquals(Map.of(FIRST, CitizenWorldContracts.INITIAL_CREW, SECOND, CitizenWorldContracts.INITIAL_CREW),
                        citizens.populationBySettlement());
                assertEquals(2 * CitizenWorldContracts.INITIAL_CREW, citizens.count());
                for (int index = 0; index < CitizenWorldContracts.INITIAL_CREW; index++) {
                    assertTrue(CitizenArchiveFile.load(path).stream().map(io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition.State::identity).toList().contains(new CitizenPopulation.Identity(
                            CitizenWorldContracts.initialIdentity(FIRST, index), FIRST)));
                }
            }
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void newbornInheritsParentsAndSurvivesCheckpointWithoutDuplication() throws IOException {
        var memory = memory();
        var staging = new MemoryBudget(WorldCitizenSession.checkpointMemoryBytes());
        var path = directory.resolve("birth.lrct");
        var mother = CitizenWorldContracts.initialIdentity(FIRST, 0);
        var father = CitizenWorldContracts.initialIdentity(FIRST, 2);
        var child = new UUID(101, 103);
        try (var settlements = settlements(memory)) {
            try (var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.HEAP)) {
                assertTrue(citizens.ensureInitialCrew(FIRST).isOk());
                assertTrue(citizens.birth(42, 0, child, mother, father, false).isErr());
                assertEquals(4, citizens.count());
                var born = citizens.birth(42, 0, child, mother, father, true).ok().toOptional().orElseThrow();
                assertEquals(child, born.id());
                assertEquals(mother, born.lineage().mother());
                assertEquals(father, born.lineage().father());
                assertEquals(0, born.life().birthDay());
                assertEquals(5, citizens.count());
                assertTrue(citizens.birth(42, 0, child, mother, father, true)
                        .isErrAnd(WorldCitizenSession.BirthAdmission.DUPLICATE_CHILD::equals));
                try (var checkpoint = citizens.prepareCheckpoint(staging).ok().toOptional().orElseThrow().toOptional().orElseThrow()) {
                    citizens.acknowledgeCheckpoint(checkpoint.write());
                }
                var saved = CitizenArchiveFile.load(path).stream()
                        .filter(state -> child.equals(state.identity().citizen())).findFirst().orElseThrow();
                assertEquals(born.genome(), saved.genome().toOptional().orElseThrow());
                assertEquals(born.life(), saved.life().toOptional().orElseThrow());
                assertEquals(born.lineage(), saved.lineage().toOptional().orElseThrow());
                assertTrue(saved.position().isNone());
            }
            try (var restored = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.NATIVE)) {
                assertEquals(5, restored.count());
                var childProfile = restored.family(FIRST, child).toOptional().orElseThrow();
                assertEquals(some(mother), childProfile.mother());
                assertEquals(some(father), childProfile.father());
                assertEquals(java.util.List.of(child),
                        restored.family(FIRST, mother).toOptional().orElseThrow().children());
                assertTrue(restored.family(SECOND, child).isNone());
                assertFalse(restored.isDirty());
                assertTrue(restored.birth(42, 0, child, mother, father, true)
                        .isErrAnd(WorldCitizenSession.BirthAdmission.DUPLICATE_CHILD::equals));
                assertFalse(restored.isDirty());
            }
        }
        assertEquals(0, memory.reservedBytes());
        assertEquals(0, staging.reservedBytes());
    }

    @Test
    void pendingBirthSurvivesReloadAndRetriesUntilResourcesAvailable() throws IOException {
        var memory = memory();
        var staging = new MemoryBudget(WorldCitizenSession.checkpointMemoryBytes());
        var path = directory.resolve("scheduled.lrct");
        var mother = CitizenWorldContracts.initialIdentity(FIRST, 0);
        var father = CitizenWorldContracts.initialIdentity(FIRST, 2);
        io.github.f000nkkk.livingrealms.core.settlement.CitizenBirthEvent event;
        try (var settlements = settlements(memory)) {
            try (var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.HEAP)) {
                assertTrue(citizens.ensureInitialCrew(FIRST).isOk());
                event = citizens.scheduleBirth(42, mother, father, true).ok().toOptional().orElseThrow();
                assertTrue(citizens.scheduleBirth(42, mother, father, true).isErr());
                assertTrue(citizens.admit(event.id(), FIRST).isErrAnd(CitizenPopulation.Admission.DUPLICATE::equals));
                assertTrue(citizens.birth(42, 0, event.id(), mother, father, true)
                        .isErrAnd(WorldCitizenSession.BirthAdmission.DUPLICATE_CHILD::equals));
                assertEquals(0, citizens.advanceDemography(42, event.dueDay() - 1, 1, id -> true).completed());
                try (var checkpoint = citizens.prepareCheckpoint(staging).ok().toOptional().orElseThrow().toOptional().orElseThrow()) {
                    citizens.acknowledgeCheckpoint(checkpoint.write());
                }
            }
            try (var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.NATIVE)) {
                assertEquals(event.dueDay() - 1, citizens.day());
                assertEquals(java.util.List.of(event), citizens.pendingBirths());
                assertEquals(0, citizens.advanceDemography(42, event.dueDay(), 1, id -> false).completed());
                assertEquals(1, citizens.pendingBirths().size());
                assertEquals(1, citizens.advanceDemography(42, event.dueDay(), 1, id -> true).completed());
                assertEquals(5, citizens.count());
                assertTrue(citizens.pendingBirths().isEmpty());
                try (var checkpoint = citizens.prepareCheckpoint(staging).ok().toOptional().orElseThrow().toOptional().orElseThrow()) {
                    citizens.acknowledgeCheckpoint(checkpoint.write());
                }
            }
            try (var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.HEAP)) {
                assertEquals(5, citizens.count());
                assertTrue(citizens.pendingBirths().isEmpty());
                assertEquals(0, citizens.advanceDemography(42, event.dueDay(), 1, id -> true).completed());
            }
        }
        assertEquals(0, memory.reservedBytes());
        assertEquals(0, staging.reservedBytes());
    }

    @Test
    void economicCycleReservesHousingAndRetriesDeliveryAcrossReload() throws IOException {
        var memory = memory();
        var staging = new MemoryBudget(WorldCitizenSession.checkpointMemoryBytes());
        var path = directory.resolve("economic-demography.lrct");
        try (var settlements = settlements(memory)) {
            long due;
            try (var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.HEAP)) {
                assertTrue(citizens.ensureInitialCrew(FIRST).isOk());
                assertTrue(citizens.ensureInitialCrew(SECOND).isOk());
                var unknown = citizens.simulateDay(42, 0, 8, 32,
                        id -> new CitizenWorldContracts.ResourceObservation(false, 1000, 10), (m, f) -> true);
                assertEquals(0, unknown.pairs().scheduled());
                var denied = citizens.simulateDay(42, 0, 8, 32,
                        id -> new CitizenWorldContracts.ResourceObservation(true, 1000, 10), (m, f) -> false);
                assertEquals(0, denied.pairs().scheduled());
                var report = citizens.simulateDay(42, 1, 8, 32,
                        id -> new CitizenWorldContracts.ResourceObservation(true, 105, id.equals(FIRST) ? 5 : 4),
                        (m, f) -> true);
                assertEquals(1, report.pairs().scheduled());
                assertEquals(1, citizens.pendingBirths().size());
                assertEquals(FIRST, citizens.pendingBirths().getFirst().settlement());
                due = citizens.pendingBirths().getFirst().dueDay();
                assertEquals(0, citizens.simulateDay(42, 2, 8, 32,
                        id -> new CitizenWorldContracts.ResourceObservation(true, 105, id.equals(FIRST) ? 5 : 4),
                        (m, f) -> true).pairs().scheduled());
                try (var checkpoint = citizens.prepareCheckpoint(staging).ok().toOptional().orElseThrow().toOptional().orElseThrow()) {
                    citizens.acknowledgeCheckpoint(checkpoint.write());
                }
            }
            try (var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.NATIVE)) {
                assertEquals(1, citizens.pendingBirths().size());
                assertEquals(0, citizens.simulateDay(42, due, 8, 0,
                        id -> new CitizenWorldContracts.ResourceObservation(true, 104, 5),
                        (m, f) -> true).births().completed());
                assertEquals(1, citizens.simulateDay(42, due, 8, 0,
                        id -> new CitizenWorldContracts.ResourceObservation(true, 105, 5),
                        (m, f) -> true).births().completed());
                assertEquals(5, citizens.countFor(FIRST));
                assertEquals(4, citizens.countFor(SECOND));
                assertTrue(citizens.pendingBirths().isEmpty());
                assertEquals(5, citizens.placeUnassigned(FIRST, new BlockPoint(0, 64, 0),
                        point -> CitizenSpawnSearch.Observation.CANDIDATE).placed()
                        + citizens.placeUnassigned(FIRST, new BlockPoint(0, 64, 0),
                        point -> CitizenSpawnSearch.Observation.CANDIDATE).placed());
            }
        }
        assertEquals(0, memory.reservedBytes());
        assertEquals(0, staging.reservedBytes());
    }

    @Test
    void householdLinksAreExclusiveAndSurviveReload() throws IOException {
        var memory = memory();
        var staging = new MemoryBudget(WorldCitizenSession.checkpointMemoryBytes());
        var path = directory.resolve("households.lrct");
        var mother = CitizenWorldContracts.initialIdentity(FIRST, 0);
        var otherMother = CitizenWorldContracts.initialIdentity(FIRST, 1);
        var father = CitizenWorldContracts.initialIdentity(FIRST, 2);
        var otherFather = CitizenWorldContracts.initialIdentity(FIRST, 3);
        try (var settlements = settlements(memory)) {
            try (var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.HEAP)) {
                assertTrue(citizens.ensureInitialCrew(FIRST).isOk());
                assertTrue(citizens.householdAllows(mother, father));
                assertFalse(citizens.householdAllows(mother, mother));
                assertEquals(2, citizens.planFamilies(42, 32, (m, f) -> true, id -> true).scheduled());
                for (var event : citizens.pendingBirths()) {
                    assertTrue(citizens.householdAllows(event.mother(), event.father()));
                    var alternative = event.father().equals(father) ? otherFather : father;
                    assertFalse(citizens.householdAllows(event.mother(), alternative));
                }
                assertEquals(2, citizens.pendingBirths().stream().map(event -> event.father()).distinct().count());
                try (var checkpoint = citizens.prepareCheckpoint(staging).ok().toOptional().orElseThrow().toOptional().orElseThrow()) {
                    citizens.acknowledgeCheckpoint(checkpoint.write());
                }
            }
            try (var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.NATIVE)) {
                var events = citizens.pendingBirths();
                assertEquals(2, events.size());
                assertEquals(2, citizens.advanceDemography(42, events.getFirst().dueDay(), 8, id -> true).completed());
                assertTrue(citizens.pendingBirths().isEmpty());
                for (var event : events) {
                    assertTrue(citizens.householdAllows(event.mother(), event.father()));
                    assertFalse(citizens.householdAllows(event.mother().equals(mother) ? otherMother : mother, event.father()));
                }
                assertEquals(6, citizens.count());
            }
        }
        assertEquals(0, memory.reservedBytes());
        assertEquals(0, staging.reservedBytes());
    }

    @Test
    void reservesPendingBirthCapacityAgainstExternalRecruitment() throws IOException {
        var memory = memory();
        try (var settlements = settlements(memory);
                var citizens = WorldCitizenSession.open(directory.resolve("capacity-birth.lrct"), settlements, memory, MemoryBackend.HEAP)) {
            assertTrue(citizens.ensureInitialCrew(FIRST).isOk());
            var mother = CitizenWorldContracts.initialIdentity(FIRST, 0);
            var father = CitizenWorldContracts.initialIdentity(FIRST, 2);
            var child = new UUID(0, 900);
            assertTrue(citizens.scheduleBirth(42, UNKNOWN, father, true).isErr());
            assertTrue(citizens.scheduleBirth(42, mother, mother, true).isErr());
            assertTrue(citizens.scheduleBirth(42, father, mother, true).isErr());
            assertTrue(citizens.birth(42, 0, child, UNKNOWN, father, true)
                    .isErrAnd(WorldCitizenSession.BirthAdmission.UNKNOWN_PARENT::equals));
            assertTrue(citizens.birth(42, 0, child, mother, UNKNOWN, true)
                    .isErrAnd(WorldCitizenSession.BirthAdmission.UNKNOWN_PARENT::equals));
            var incomplete = new UUID(0, 901);
            assertTrue(citizens.admit(incomplete, FIRST).isOk());
            assertTrue(citizens.birth(42, 0, child, incomplete, father, true)
                    .isErrAnd(WorldCitizenSession.BirthAdmission.INCOMPLETE_PARENT::equals));
            assertTrue(citizens.birth(42, 0, child, mother, incomplete, true)
                    .isErrAnd(WorldCitizenSession.BirthAdmission.INCOMPLETE_PARENT::equals));
            var event = citizens.scheduleBirth(42, mother, father, true).ok().toOptional().orElseThrow();
            for (int index = citizens.count(); index < WorldCitizenSession.CAPACITY - 1; index++) {
                assertTrue(citizens.admit(new UUID(0, index + 1000), FIRST).isOk());
            }
            assertEquals(0, citizens.availableAdmissionSlots());
            assertTrue(citizens.admit(new UUID(0, 9999), FIRST)
                    .isErrAnd(CitizenPopulation.Admission.CAPACITY::equals));
            assertTrue(citizens.ensureInitialCrew(SECOND).isErrAnd(CitizenPopulation.Admission.CAPACITY::equals));
            assertTrue(citizens.scheduleBirth(42, CitizenWorldContracts.initialIdentity(FIRST, 1),
                    CitizenWorldContracts.initialIdentity(FIRST, 3), true).isErr());
            assertTrue(citizens.birth(42, 0, child, mother, father, true)
                    .isErrAnd(error -> error.equals(new WorldCitizenSession.BirthPopulation(CitizenPopulation.Admission.CAPACITY))));
            assertEquals(new WorldCitizenSession.PairingReport(0, 0),
                    citizens.planFamilies(42, 32, (m, f) -> true, id -> true));
            var report = citizens.advanceDemography(42, event.dueDay(), 8, id -> true);
            assertEquals(1, report.completed());
            assertEquals(0, report.cancelled());
            assertEquals(0, report.remaining());
            assertEquals(WorldCitizenSession.CAPACITY, citizens.count());
            assertThrows(IllegalArgumentException.class, () -> citizens.advanceDemography(42, 0, 8, id -> true));
            assertThrows(IllegalArgumentException.class, () -> citizens.advanceDemography(42, citizens.day(), -1, id -> true));
            assertThrows(IllegalArgumentException.class, () -> citizens.simulateDay(42, citizens.day(), 0, -1,
                    id -> new CitizenWorldContracts.ResourceObservation(true, 1000, 1000), (m, f) -> true));
            assertThrows(IllegalArgumentException.class, () -> citizens.simulateDay(42, citizens.day(), -1, 0,
                    id -> new CitizenWorldContracts.ResourceObservation(true, 1000, 1000), (m, f) -> true));
            assertThrows(IllegalArgumentException.class, () -> citizens.simulateDay(42, 0, 0, 0,
                    id -> new CitizenWorldContracts.ResourceObservation(true, 1000, 1000), (m, f) -> true));
            assertThrows(IllegalArgumentException.class, () -> new CitizenWorldContracts.ResourceObservation(true, -1, 0));
            assertThrows(IllegalArgumentException.class, () -> new CitizenWorldContracts.ResourceObservation(true, 0, -1));
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void conflictingHistoricalHouseholdsFailClosedAndExpiredBirthsCancel() throws IOException {
        var memory = memory();
        try (var settlements = settlements(memory);
                var citizens = WorldCitizenSession.open(directory.resolve("conflicts.lrct"), settlements, memory, MemoryBackend.HEAP)) {
            assertTrue(citizens.ensureInitialCrew(FIRST).isOk());
            var mother = CitizenWorldContracts.initialIdentity(FIRST, 0);
            var otherMother = CitizenWorldContracts.initialIdentity(FIRST, 1);
            var father = CitizenWorldContracts.initialIdentity(FIRST, 2);
            var otherFather = CitizenWorldContracts.initialIdentity(FIRST, 3);
            // Trusted direct admission can represent previously existing historical links.
            assertTrue(citizens.birth(42, 0, new UUID(0, 500), mother, father, true).isOk());
            assertTrue(citizens.birth(42, 0, new UUID(0, 501), mother, otherFather, true).isOk());
            assertFalse(citizens.householdAllows(mother, father));
            assertFalse(citizens.householdAllows(otherMother, otherFather));
            assertEquals(0, citizens.planFamilies(42, 32, (m, f) -> true, id -> true).scheduled());
            assertTrue(citizens.ensureInitialCrew(SECOND).isOk());
            var event = citizens.scheduleBirth(42, CitizenWorldContracts.initialIdentity(SECOND, 0),
                    CitizenWorldContracts.initialIdentity(SECOND, 2), true).ok().toOptional().orElseThrow();
            var report = citizens.advanceDemography(42, 65L * 365, 8, id -> true);
            assertEquals(1, report.cancelled());
            assertFalse(citizens.pendingBirths().contains(event));
            assertEquals(0, citizens.planFamilies(42, 32, (m, f) -> true, id -> true).scheduled());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void failureToAllocateBirthQueueClosesRestoredEcs() throws IOException {
        var memory = new MemoryBudget(SettlementRegistry.memoryBytes(2) + 65536);
        try (var settlements = settlements(memory)) {
            long baseline = memory.reservedBytes();
            assertThrows(IOException.class, () -> WorldCitizenSession.open(directory.resolve("queue-memory.lrct"),
                    settlements, memory, MemoryBackend.HEAP));
            assertEquals(baseline, memory.reservedBytes());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void failureToAllocateIdentityIndexClosesBothPreviouslyAllocatedArenas() throws IOException {
        var memory = new MemoryBudget(SettlementRegistry.memoryBytes(2) + WorldCitizenSession.ARENA_BYTES
                - io.github.f000nkkk.livingrealms.core.settlement.CitizenIdentityIndex.MEMORY_BYTES);
        try (var settlements = settlements(memory)) {
            long baseline = memory.reservedBytes();
            assertThrows(IOException.class, () -> WorldCitizenSession.open(directory.resolve("identity-memory.lrct"),
                    settlements, memory, MemoryBackend.HEAP));
            assertEquals(baseline, memory.reservedBytes());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void pairingBudgetAndMaternalCooldownAreEnforced() throws IOException {
        var memory = memory();
        try (var settlements = settlements(memory);
                var citizens = WorldCitizenSession.open(directory.resolve("pairing.lrct"), settlements, memory, MemoryBackend.HEAP)) {
            assertEquals(new WorldCitizenSession.PairingReport(0, 0), citizens.planFamilies(42, 32, (m, f) -> true, id -> true));
            assertTrue(citizens.ensureInitialCrew(FIRST).isOk());
            var mother = CitizenWorldContracts.initialIdentity(FIRST, 0);
            var father = CitizenWorldContracts.initialIdentity(FIRST, 2);
            assertTrue(citizens.birth(42, 0, new UUID(101, 105), mother, father, true).isOk());
            assertEquals(new WorldCitizenSession.PairingReport(0, 0), citizens.planFamilies(42, 0, (m, f) -> true, id -> true));
            assertEquals(0, citizens.planFamilies(42, 32, (m, f) -> m.equals(mother), id -> true).scheduled());
            citizens.advanceDemography(42, CitizenWorldContracts.BIRTH_COOLDOWN_DAYS, 0, id -> true);
            assertEquals(1, citizens.planFamilies(42, 32, (m, f) -> m.equals(mother), id -> true).scheduled());
            assertThrows(IllegalArgumentException.class, () -> citizens.planFamilies(42, -1, (m, f) -> true, id -> true));
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void foundingPlacementUsesTheSameUpperTerraceAsPreviewWithoutScanningTwice() throws IOException {
        var memory = memory();
        var anchor = new BlockPoint(0, 64, 0);
        var terrace = java.util.Set.of(new BlockPoint(3, 66, -1), new BlockPoint(3, 66, 0),
                new BlockPoint(3, 66, 1), new BlockPoint(3, 66, 2));
        try (var settlements = settlements(memory);
                var citizens = WorldCitizenSession.open(directory.resolve("terrace.lrct"),
                        settlements, memory, MemoryBackend.HEAP)) {
            assertTrue(citizens.ensureInitialCrew(FIRST).isOk());
            var visits = new java.util.HashSet<BlockPoint>();
            assertEquals(new CitizenWorldContracts.PlacementReport(4, 0),
                    citizens.placeUnassigned(FIRST, anchor, point -> {
                        assertTrue(visits.add(point));
                        return terrace.contains(point) ? CitizenSpawnSearch.Observation.CANDIDATE
                                : CitizenSpawnSearch.Observation.BLOCKED;
                    }));
            assertEquals(terrace, citizens.positionedCitizens(FIRST).stream()
                    .map(state -> state.position().toOptional().orElseThrow())
                    .collect(java.util.stream.Collectors.toSet()));
            assertTrue(visits.size() <= CitizenSpawnSearch.MAX_FOUNDING_PROBES);
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void placementIsBoundedDistinctRetryableAndPersistent() throws IOException {
        var memory = memory();
        var path = directory.resolve("placed.lrct");
        var anchor = new BlockPoint(0, 64, 0);
        try (var settlements = settlements(memory)) {
            try (var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.HEAP)) {
                assertTrue(citizens.ensureInitialCrew(FIRST).isOk());
                assertTrue(citizens.ensureInitialCrew(SECOND).isOk());
                assertTrue(citizens.admit(new UUID(0, 99), FIRST).isOk());
                var unplaced = citizens.placementBySettlement();
                assertEquals(new CitizenWorldContracts.PopulationStatus(0, 5), unplaced.get(FIRST));
                assertEquals(new CitizenWorldContracts.PopulationStatus(0, 4), unplaced.get(SECOND));
                assertEquals(9, unplaced.values().stream().reduce(CitizenWorldContracts.PopulationStatus.EMPTY,
                        CitizenWorldContracts.PopulationStatus::plus).total());
                assertThrows(UnsupportedOperationException.class, () -> unplaced.clear());
                assertTrue(citizens.positionedCitizens(FIRST).isEmpty());
                var blocked = citizens.placeUnassigned(FIRST, anchor, ignored -> CitizenSpawnSearch.Observation.UNAVAILABLE);
                assertEquals(new CitizenWorldContracts.PlacementReport(0, 5), blocked);
                var first = citizens.placeUnassigned(FIRST, anchor, ignored -> CitizenSpawnSearch.Observation.CANDIDATE);
                assertEquals(new CitizenWorldContracts.PlacementReport(4, 1), first);
                assertEquals(new CitizenWorldContracts.PopulationStatus(4, 1), citizens.placementBySettlement().get(FIRST));
                assertEquals(new CitizenWorldContracts.PopulationStatus(0, 5), unplaced.get(FIRST));
                var second = citizens.placeUnassigned(FIRST, anchor, ignored -> CitizenSpawnSearch.Observation.CANDIDATE);
                assertEquals(new CitizenWorldContracts.PlacementReport(1, 0), second);
                assertEquals(new CitizenWorldContracts.PopulationStatus(5, 4),
                        citizens.placementBySettlement().values().stream().reduce(CitizenWorldContracts.PopulationStatus.EMPTY,
                                CitizenWorldContracts.PopulationStatus::plus));
                assertEquals(5, citizens.positionedCitizens(FIRST).size());
                assertTrue(citizens.positionedCitizens(SECOND).isEmpty());
                assertThrows(NullPointerException.class, () -> citizens.positionedCitizens(null));
                assertEquals(new CitizenWorldContracts.PlacementReport(0, 0),
                        citizens.placeUnassigned(FIRST, anchor, ignored -> { throw new AssertionError("Unexpected probe"); }));
                var staging = new MemoryBudget(WorldCitizenSession.checkpointMemoryBytes());
                try (var snapshot = citizens.prepareCheckpoint(staging).ok().toOptional().orElseThrow().toOptional().orElseThrow()) {
                    snapshot.write();
                }
                var states = CitizenArchiveFile.load(path);
                assertEquals(9, states.size());
                assertEquals(5, states.stream().filter(state -> FIRST.equals(state.identity().settlement()))
                        .map(state -> state.position().toOptional().orElseThrow()).distinct().count());
                assertTrue(states.stream().filter(state -> SECOND.equals(state.identity().settlement()))
                        .allMatch(state -> state.position().isNone()));
                assertEquals(0, staging.reservedBytes());
            }
            try (var restored = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.NATIVE)) {
                assertEquals(new CitizenWorldContracts.PlacementReport(0, 0),
                        restored.placeUnassigned(FIRST, anchor, ignored -> { throw new AssertionError("Unexpected probe"); }));
                assertFalse(restored.isDirty());
                assertEquals(9, restored.count());
                assertEquals(new CitizenWorldContracts.PopulationStatus(5, 0), restored.placementBySettlement().get(FIRST));
                assertThrows(NullPointerException.class, () -> restored.placeUnassigned(null, anchor, ignored -> null));
                assertThrows(NullPointerException.class, () -> restored.placeUnassigned(FIRST, null, ignored -> null));
                assertThrows(NullPointerException.class, () -> restored.placeUnassigned(FIRST, anchor, null));
            }
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void projectionRotationVisitsPlacedAndUnplacedRowsAcrossSettlementsAndReload() throws IOException {
        var memory = memory();
        var staging = new MemoryBudget(WorldCitizenSession.checkpointMemoryBytes());
        var path = directory.resolve("projection.lrct");
        try (var settlements = settlements(memory)) {
            try (var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.HEAP)) {
                assertEquals(0, citizens.projectionTurn(8).nextIndex());
                assertTrue(citizens.projectionTurn(0).candidate().isNone());
                var last = citizens.admit(new UUID(0, 3), SECOND).ok().toOptional().orElseThrow();
                var first = citizens.admit(new UUID(0, 1), FIRST).ok().toOptional().orElseThrow();
                assertTrue(citizens.admit(new UUID(0, 2), FIRST).isOk());
                assertTrue(citizens.place(first, WORLD, new BlockPoint(0, 64, 0)).isOk());
                assertTrue(citizens.place(last, WORLD, new BlockPoint(144, 64, 0)).isOk());
                var turn = citizens.projectionTurn(0);
                assertEquals(1, turn.nextIndex());
                assertEquals(FIRST, turn.candidate().toOptional().orElseThrow().settlement().id());
                assertEquals(new UUID(0, 1), turn.candidate().toOptional().orElseThrow().state().identity().citizen());
                var waiting = citizens.projectionTurn(turn.nextIndex());
                assertEquals(2, waiting.nextIndex());
                var unplaced = waiting.candidate().toOptional().orElseThrow();
                assertEquals(new UUID(0, 2), unplaced.state().identity().citizen());
                assertTrue(unplaced.state().position().isNone());
                var origin = new BlockPoint(0, 64, 0);
                assertTrue(turn.candidate().toOptional().orElseThrow().matchesLocation(WORLD, origin));
                assertFalse(turn.candidate().toOptional().orElseThrow().matchesLocation(WORLD, new BlockPoint(1, 64, 0)));
                assertFalse(turn.candidate().toOptional().orElseThrow().matchesLocation(new NamespacedId("test", "other"), origin));
                assertFalse(unplaced.matchesLocation(WORLD, origin));
                var end = citizens.projectionTurn(waiting.nextIndex());
                assertEquals(0, end.nextIndex());
                assertEquals(SECOND, end.candidate().toOptional().orElseThrow().settlement().id());
                assertEquals(new UUID(0, 3), end.candidate().toOptional().orElseThrow().state().identity().citizen());
                assertEquals(turn, citizens.projectionTurn(3));
                assertEquals(end, citizens.projectionTurn(-1));
                try (var checkpoint = citizens.prepareCheckpoint(staging).ok().toOptional().orElseThrow().toOptional().orElseThrow()) {
                    citizens.acknowledgeCheckpoint(checkpoint.write());
                }
                assertFalse(citizens.isDirty());
                assertEquals(turn, citizens.projectionTurn(0));
                assertFalse(citizens.isDirty());
            }
            try (var restored = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.NATIVE)) {
                assertEquals(new UUID(0, 3), restored.projectionTurn(2).candidate().toOptional().orElseThrow()
                        .state().identity().citizen());
                assertTrue(restored.projectionTurn(1).candidate().toOptional().orElseThrow().state().position().isNone());
                assertFalse(restored.isDirty());
            }
        }
        assertEquals(0, memory.reservedBytes());
        assertEquals(0, staging.reservedBytes());
    }

    @Test
    void foundingPreviewDoesNotDirtyExistingWorldSession() throws IOException {
        var memory = memory();
        try (var settlements = settlements(memory)) {
            assertTrue(settlements.count() > 0);
            var first = settlements.registry().find(FIRST).toOptional().orElseThrow();
            var origin = new BlockPoint(0, 64, 0);
            var revision = settlements.registry().revision();
            assertTrue(settlements.previewFounding(first.founder(), WORLD, origin, false).isErr());
            assertTrue(settlements.previewFounding(new UUID(0, 12345), WORLD, origin, true).isErr());
            var candidate = settlements.foundingBounds(WORLD, origin).ok().toOptional().orElseThrow();
            assertTrue(candidate.intersects(first.territory()));
            assertEquals(144, candidate.max().x() - candidate.min().x() + 1);
            assertEquals(144, candidate.max().z() - candidate.min().z() + 1);
            assertEquals(revision, settlements.registry().revision());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void logicalStepChecksExpectedLocationOccupancyAndTerritoryAndPersists() throws IOException {
        var memory = memory();
        var staging = new MemoryBudget(WorldCitizenSession.checkpointMemoryBytes());
        var path = directory.resolve("steps.lrct");
        var firstId = new UUID(0, 1);
        var secondId = new UUID(0, 2);
        var origin = new BlockPoint(0, 64, 0);
        var occupied = new BlockPoint(1, 64, 0);
        var next = new BlockPoint(0, 65, 1);
        try (var settlements = settlements(memory)) {
            try (var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.HEAP)) {
                var first = citizens.admit(firstId, FIRST).ok().toOptional().orElseThrow();
                var second = citizens.admit(secondId, FIRST).ok().toOptional().orElseThrow();
                assertEquals(WorldCitizenSession.StepFailure.UNKNOWN_CITIZEN,
                        citizens.step(new UUID(0, 9), WORLD, origin, next).err().toOptional().orElseThrow());
                assertEquals(WorldCitizenSession.StepFailure.STALE_POSITION,
                        citizens.step(firstId, WORLD, origin, next).err().toOptional().orElseThrow());
                assertTrue(citizens.place(first, WORLD, origin).isOk());
                assertTrue(citizens.place(second, WORLD, occupied).isOk());
                try (var checkpoint = citizens.prepareCheckpoint(staging).ok().toOptional().orElseThrow().toOptional().orElseThrow()) {
                    citizens.acknowledgeCheckpoint(checkpoint.write());
                }
                assertEquals(WorldCitizenSession.StepFailure.OCCUPIED,
                        citizens.step(firstId, WORLD, origin, occupied).err().toOptional().orElseThrow());
                for (var invalid : java.util.List.of(origin, new BlockPoint(1, 64, 1),
                        new BlockPoint(0, 66, 1), new BlockPoint(Integer.MIN_VALUE, 64, 0))) {
                    assertEquals(WorldCitizenSession.StepFailure.INVALID_STEP,
                            citizens.step(firstId, WORLD, origin, invalid).err().toOptional().orElseThrow());
                }
                assertEquals(WorldCitizenSession.StepFailure.OUTSIDE_TERRITORY,
                        citizens.step(firstId, new NamespacedId("test", "other"), origin, next).err().toOptional().orElseThrow());
                assertFalse(citizens.isDirty());
                assertEquals(next, citizens.step(firstId, WORLD, origin, next).ok().toOptional().orElseThrow());
                assertTrue(citizens.isDirty());
                assertEquals(WorldCitizenSession.StepFailure.STALE_POSITION,
                        citizens.step(firstId, WORLD, origin, new BlockPoint(-1, 64, 0)).err().toOptional().orElseThrow());
                assertEquals(next, citizens.position(first).toOptional().orElseThrow());
                assertEquals(occupied, citizens.position(second).toOptional().orElseThrow());
                assertEquals(2, citizens.count());
                var farther = new BlockPoint(0, 65, 2);
                assertEquals(farther, citizens.step(firstId, WORLD, next, farther).ok().toOptional().orElseThrow());
                assertEquals(next, citizens.step(firstId, WORLD, farther, next).ok().toOptional().orElseThrow());
                try (var checkpoint = citizens.prepareCheckpoint(staging).ok().toOptional().orElseThrow().toOptional().orElseThrow()) {
                    citizens.acknowledgeCheckpoint(checkpoint.write());
                }
            }
            try (var restored = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.NATIVE)) {
                assertTrue(restored.projectionTurn(0).candidate().toOptional().orElseThrow().matchesLocation(WORLD, next));
                assertFalse(restored.isDirty());
            }
        }
        assertEquals(0, memory.reservedBytes());
        assertEquals(0, staging.reservedBytes());
    }

    @Test
    void fractionalRestPersistsAndRejectsAnOldIntegerMovementRequest() throws IOException {
        var memory = memory();
        var staging = new MemoryBudget(WorldCitizenSession.checkpointMemoryBytes());
        var path = directory.resolve("fractional-rest.lrct");
        var id = new UUID(0, 1);
        var source = new BlockPoint(0, 64, 0);
        var rest = new CitizenPosition.Rest(source, 512);
        try (var settlements = settlements(memory)) {
            try (var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.HEAP)) {
                var ref = citizens.admit(id, FIRST).ok().toOptional().orElseThrow();
                assertEquals(rest, citizens.placeRest(ref, WORLD, rest).ok().toOptional().orElseThrow());
                try (var checkpoint = citizens.prepareCheckpoint(staging).ok().toOptional().orElseThrow().toOptional().orElseThrow()) {
                    citizens.acknowledgeCheckpoint(checkpoint.write());
                }
            }
            try (var restored = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.NATIVE)) {
                assertEquals(rest, restored.positionedCitizens(FIRST).getFirst().rest().toOptional().orElseThrow());
                assertEquals(WorldCitizenSession.StepFailure.STALE_POSITION, restored.step(id, WORLD,
                        source, new BlockPoint(1, 64, 0)).err().toOptional().orElseThrow());
                assertFalse(restored.isDirty());
            }
        }
        assertEquals(0, memory.reservedBytes());
        assertEquals(0, staging.reservedBytes());
    }

    @Test
    void terrainStepCommitsMeasuredRestAndRejectsOversizeOrStaleSteps() throws IOException {
        var memory = memory();
        try (var settlements = settlements(memory);
             var citizens = WorldCitizenSession.open(directory.resolve("terrain-step.lrct"), settlements,
                     memory, MemoryBackend.HEAP)) {
            var id = new UUID(0, 1);
            var ref = citizens.admit(id, FIRST).ok().toOptional().orElseThrow();
            var lower = new CitizenPosition.Rest(new BlockPoint(0, 64, 0), 0);
            var slab = new CitizenPosition.Rest(new BlockPoint(1, 64, 0), 512);
            assertTrue(citizens.placeRest(ref, WORLD, lower).isOk());
            assertTrue(citizens.stepRest(id, WORLD, lower,
                    new CitizenPosition.Rest(new BlockPoint(2, 64, 0), 0))
                    .isErrAnd(WorldCitizenSession.StepFailure.INVALID_STEP::equals));
            assertTrue(citizens.stepRest(id, WORLD, lower, new CitizenPosition.Rest(slab.point(), 513))
                    .isErrAnd(WorldCitizenSession.StepFailure.INVALID_STEP::equals));
            assertEquals(slab, citizens.stepRest(id, WORLD, lower, slab).ok().toOptional().orElseThrow());
            assertEquals(slab, citizens.positionedCitizens(FIRST).getFirst().rest().toOptional().orElseThrow());
            assertTrue(citizens.stepRest(id, WORLD, lower, slab)
                    .isErrAnd(WorldCitizenSession.StepFailure.STALE_POSITION::equals));
            assertEquals(lower, citizens.stepRest(id, WORLD, slab, lower).ok().toOptional().orElseThrow());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void scaffoldClimbCommitsOnlyOneVerticalDryRungAndPersistsAcrossReload() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var memory = memory();
            var staging = new MemoryBudget(WorldCitizenSession.checkpointMemoryBytes());
            var path = directory.resolve("scaffold-climb-" + backend + ".lrct");
            var id = new UUID(0, 1);
            var blocker = new UUID(0, 2);
            var bottom = new CitizenPosition.Rest(new BlockPoint(0, 64, 0), 0);
            var top = new CitizenPosition.Rest(new BlockPoint(0, 65, 0), 0);
            try (var settlements = settlements(memory)) {
                try (var citizens = WorldCitizenSession.open(path, settlements, memory, backend)) {
                    var ref = citizens.admit(id, FIRST).ok().toOptional().orElseThrow();
                    var other = citizens.admit(blocker, FIRST).ok().toOptional().orElseThrow();
                    assertTrue(citizens.placeRest(ref, WORLD, bottom).isOk());
                    assertTrue(citizens.placeRest(other, WORLD, top).isOk());
                    try (var checkpoint = citizens.prepareCheckpoint(staging).ok().toOptional().orElseThrow().toOptional().orElseThrow()) {
                        citizens.acknowledgeCheckpoint(checkpoint.write());
                    }
                    assertTrue(citizens.climbScaffold(id, WORLD, bottom, top)
                            .isErrAnd(WorldCitizenSession.StepFailure.OCCUPIED::equals));
                    assertTrue(citizens.climbScaffold(id, WORLD, bottom,
                            new CitizenPosition.Rest(new BlockPoint(1, 65, 0), 0))
                            .isErrAnd(WorldCitizenSession.StepFailure.INVALID_STEP::equals));
                    assertTrue(citizens.climbScaffold(id, WORLD, bottom,
                            new CitizenPosition.Rest(new BlockPoint(0, 66, 0), 0))
                            .isErrAnd(WorldCitizenSession.StepFailure.INVALID_STEP::equals));
                    assertTrue(citizens.climbScaffold(id, WORLD, bottom,
                            new CitizenPosition.Rest(top.point(), 1))
                            .isErrAnd(WorldCitizenSession.StepFailure.INVALID_STEP::equals));
                    assertTrue(citizens.climbScaffold(id, WORLD, top, bottom)
                            .isErrAnd(WorldCitizenSession.StepFailure.STALE_POSITION::equals));
                    assertFalse(citizens.isDirty());
                    assertEquals(bottom, citizens.positionedCitizens(FIRST).stream()
                            .filter(row -> row.identity().citizen().equals(id)).findFirst().orElseThrow().rest().toOptional().orElseThrow());
                    assertTrue(citizens.unplace(other).isOk());
                    assertEquals(top, citizens.climbScaffold(id, WORLD, bottom, top).ok().toOptional().orElseThrow());
                    assertTrue(citizens.isDirty());
                    try (var checkpoint = citizens.prepareCheckpoint(staging).ok().toOptional().orElseThrow().toOptional().orElseThrow()) {
                        citizens.acknowledgeCheckpoint(checkpoint.write());
                    }
                }
                try (var restored = WorldCitizenSession.open(path, settlements, memory, backend)) {
                    assertEquals(top, restored.positionedCitizens(FIRST).getFirst().rest().toOptional().orElseThrow());
                    assertFalse(restored.isDirty());
                    assertEquals(bottom, restored.climbScaffold(id, WORLD, top, bottom).ok().toOptional().orElseThrow());
                    assertTrue(restored.isDirty());
                }
            }
            assertEquals(0, memory.reservedBytes());
            assertEquals(0, staging.reservedBytes());
        }
    }

    @Test
    void recoveryChangesHeightInPlaceOrMovesNearbyWithoutOverwritingOccupiedRest() throws IOException {
        var memory = memory();
        try (var settlements = settlements(memory);
             var citizens = WorldCitizenSession.open(directory.resolve("recover-rest.lrct"), settlements,
                     memory, MemoryBackend.HEAP)) {
            var id = new UUID(0, 1);
            var ref = citizens.admit(id, FIRST).ok().toOptional().orElseThrow();
            var other = citizens.admit(new UUID(0, 2), FIRST).ok().toOptional().orElseThrow();
            var original = new CitizenPosition.Rest(new BlockPoint(0, 64, 0), 512);
            var lowered = new CitizenPosition.Rest(original.point(), 0);
            var nearby = new CitizenPosition.Rest(new BlockPoint(1, 64, 1), 192);
            assertTrue(citizens.placeRest(ref, WORLD, original).isOk());
            assertTrue(citizens.placeRest(other, WORLD, nearby).isOk());
            assertTrue(citizens.recoverRest(id, WORLD, original, nearby)
                    .isErrAnd(WorldCitizenSession.StepFailure.OCCUPIED::equals));
            assertTrue(citizens.recoverRest(id, WORLD, original, original)
                    .isErrAnd(WorldCitizenSession.StepFailure.INVALID_STEP::equals));
            assertTrue(citizens.recoverRest(id, WORLD, original,
                    new CitizenPosition.Rest(new BlockPoint(12, 64, 0), 0))
                    .isErrAnd(WorldCitizenSession.StepFailure.INVALID_STEP::equals));
            assertEquals(lowered, citizens.recoverRest(id, WORLD, original, lowered).ok().toOptional().orElseThrow());
            assertTrue(citizens.recoverRest(id, WORLD, original, nearby)
                    .isErrAnd(WorldCitizenSession.StepFailure.STALE_POSITION::equals));
            assertTrue(citizens.unplace(other).isOk());
            assertEquals(nearby, citizens.recoverRest(id, WORLD, lowered, nearby).ok().toOptional().orElseThrow());
            assertEquals(nearby, citizens.positionedCitizens(FIRST).getFirst().rest().toOptional().orElseThrow());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void stepRejectsTerritoryBoundaryAndIgnoresForeignAndUnplacedRows() throws IOException {
        var memory = memory();
        var staging = new MemoryBudget(WorldCitizenSession.checkpointMemoryBytes());
        try (var settlements = settlements(memory);
                var citizens = WorldCitizenSession.open(directory.resolve("step-boundary.lrct"),
                        settlements, memory, MemoryBackend.HEAP)) {
            var foreign = citizens.admit(new UUID(0, 1), SECOND).ok().toOptional().orElseThrow();
            assertTrue(citizens.place(foreign, WORLD, new BlockPoint(80, 64, 0)).isOk());
            assertTrue(citizens.admit(new UUID(0, 2), FIRST).isOk());
            var moverId = new UUID(0, 3);
            var mover = citizens.admit(moverId, FIRST).ok().toOptional().orElseThrow();
            var boundary = new BlockPoint(79, 64, 0);
            assertTrue(citizens.place(mover, WORLD, boundary).isOk());
            try (var checkpoint = citizens.prepareCheckpoint(staging).ok().toOptional().orElseThrow().toOptional().orElseThrow()) {
                citizens.acknowledgeCheckpoint(checkpoint.write());
            }
            assertEquals(WorldCitizenSession.StepFailure.OUTSIDE_TERRITORY,
                    citizens.step(moverId, WORLD, boundary, new BlockPoint(80, 64, 0)).err().toOptional().orElseThrow());
            assertFalse(citizens.isDirty());
            var inside = new BlockPoint(78, 64, 0);
            assertEquals(inside, citizens.step(moverId, WORLD, boundary, inside).ok().toOptional().orElseThrow());
            assertTrue(citizens.isDirty());
            assertEquals(new BlockPoint(80, 64, 0), citizens.position(foreign).toOptional().orElseThrow());
            assertEquals(3, citizens.count());
        }
        assertEquals(0, memory.reservedBytes());
        assertEquals(0, staging.reservedBytes());
    }

    @Test
    void unplacingKeepsIdentityAndDirtyStateAcrossCheckpoint() throws IOException {
        var memory = memory();
        var staging = new MemoryBudget(WorldCitizenSession.checkpointMemoryBytes());
        var path = directory.resolve("unplaced.lrct");
        var anchor = new BlockPoint(0, 64, 0);
        try (var settlements = settlements(memory)) {
            try (var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.HEAP)) {
                var reference = citizens.admit(new UUID(0, 77), FIRST).ok().toOptional().orElseThrow();
                assertTrue(citizens.place(reference, WORLD, anchor).isOk());
                try (var checkpoint = citizens.prepareCheckpoint(staging).ok().toOptional().orElseThrow().toOptional().orElseThrow()) {
                    citizens.acknowledgeCheckpoint(checkpoint.write());
                }
                assertFalse(citizens.isDirty());
                assertTrue(citizens.unplace(reference).isOkAnd(Boolean.TRUE::equals));
                assertTrue(citizens.isDirty());
                assertTrue(citizens.position(reference).isNone());
                assertEquals(new CitizenPopulation.Identity(new UUID(0, 77), FIRST),
                        citizens.identity(reference).toOptional().orElseThrow());
                try (var checkpoint = citizens.prepareCheckpoint(staging).ok().toOptional().orElseThrow().toOptional().orElseThrow()) {
                    citizens.acknowledgeCheckpoint(checkpoint.write());
                }
                assertFalse(citizens.isDirty());
                assertTrue(citizens.unplace(reference).isOkAnd(Boolean.FALSE::equals));
                assertFalse(citizens.isDirty());
                assertTrue(citizens.positionedCitizens(FIRST).isEmpty());
                assertEquals(1, citizens.countFor(FIRST));
            }
            try (var restored = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.NATIVE)) {
                assertFalse(restored.isDirty());
                assertEquals(1, restored.countFor(FIRST));
                assertTrue(restored.positionedCitizens(FIRST).isEmpty());
                assertEquals(new CitizenWorldContracts.PlacementReport(1, 0),
                        restored.placeUnassigned(FIRST, anchor, ignored -> CitizenSpawnSearch.Observation.CANDIDATE));
                assertTrue(restored.isDirty());
                assertEquals(new UUID(0, 77), restored.positionedCitizens(FIRST).getFirst().identity().citizen());
            }
        }
        assertEquals(0, memory.reservedBytes());
        assertEquals(0, staging.reservedBytes());
    }

    @Test
    void foreignIdentityAndInsufficientCapacityRefuseWithoutAddingRows() throws IOException {
        var memory = memory();
        try (var settlements = settlements(memory);
                var citizens = WorldCitizenSession.open(directory.resolve("citizens.lrct"), settlements, memory, MemoryBackend.HEAP)) {
            assertTrue(citizens.admit(CitizenWorldContracts.initialIdentity(FIRST, 2), SECOND).isOk());
            assertTrue(citizens.ensureInitialCrew(FIRST).isErrAnd(CitizenPopulation.Admission.DUPLICATE::equals));
            assertEquals(1, citizens.count());
            assertEquals(0, citizens.countFor(FIRST));
            for (int index = 1; index < WorldCitizenSession.CAPACITY - CitizenWorldContracts.INITIAL_CREW + 1; index++) {
                assertTrue(citizens.admit(new UUID(0, index), SECOND).isOk());
            }
            int before = citizens.count();
            assertTrue(citizens.ensureInitialCrew(SECOND).isErrAnd(CitizenPopulation.Admission.CAPACITY::equals));
            assertEquals(before, citizens.count());
        }
        assertEquals(0, memory.reservedBytes());
    }

    private static int demographicArenaBytes(int components) {
        int registryBytes = WorldCitizenSession.CAPACITY * (5 * Integer.BYTES + Byte.BYTES + Long.BYTES);
        int rowBytes = Long.BYTES + (int) CitizenPopulation.SCHEMA.rowBytes();
        int bytes = registryBytes + 32 * rowBytes;
        if (components >= 1) {
            rowBytes += (int) CitizenGenomeStorage.SCHEMA.rowBytes();
            bytes += 32 * rowBytes;
        }
        if (components >= 2) {
            rowBytes += (int) CitizenLifeStorage.SCHEMA.rowBytes();
            bytes += 32 * rowBytes;
        }
        if (components >= 3) {
            rowBytes += (int) CitizenLineageStorage.SCHEMA.rowBytes();
            bytes += 32 * rowBytes;
        }
        return bytes;
    }

    private static CitizenPosition.State profileRow(UUID id, int components, CitizenLifeProfile.Sex sex) {
        return new CitizenPosition.State(new CitizenPopulation.Identity(id, FIRST), none(),
                components >= 1 ? some(CitizenGenetics.founder(42, id)) : none(),
                components >= 2 ? some(new CitizenLifeProfile(sex, -25L * 365)) : none(),
                components >= 3 ? some(new CitizenLineage.Founder()) : none());
    }

    @Test
    void newbornAllocationFailureAtEachComponentRollsBackIdentityAndKeepsDueEvent() throws IOException {
        var memory = memory();
        var mother = new UUID(0, 700);
        var father = new UUID(0, 701);
        var child = new UUID(0, 702);
        try (var settlements = settlements(memory)) {
            for (int stage = 1; stage <= 3; stage++) {
                var path = directory.resolve("birth-allocation-" + stage + ".lrct");
                var rows = new java.util.ArrayList<CitizenPosition.State>();
                rows.add(profileRow(mother, 3, CitizenLifeProfile.Sex.FEMALE));
                rows.add(profileRow(father, 3, CitizenLifeProfile.Sex.MALE));
                int fillerCount = stage == 3 ? 30 : 32;
                for (int index = 0; index < fillerCount; index++) {
                    rows.add(profileRow(new UUID(0, 800 + index), stage, CitizenLifeProfile.Sex.MALE));
                }
                CitizenArchiveFile.save(path, rows);
                try (var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.HEAP,
                        demographicArenaBytes(3))) {
                    int before = citizens.count();
                    var rejected = citizens.birth(42, 0, child, mother, father, true);
                    assertTrue(rejected.isErr());
                    var failure = rejected.err().toOptional().orElseThrow();
                    switch (stage) {
                        case 1 -> assertInstanceOf(WorldCitizenSession.BirthGenome.class, failure);
                        case 2 -> assertInstanceOf(WorldCitizenSession.BirthLife.class, failure);
                        case 3 -> assertInstanceOf(WorldCitizenSession.BirthLineage.class, failure);
                        default -> throw new AssertionError("Invalid stage");
                    }
                    assertEquals(before, citizens.count());
                    assertFalse(citizens.isDirty());
                    assertTrue(citizens.birth(42, 0, child, mother, father, true).isErr());
                    assertEquals(before, citizens.count());
                    var event = citizens.scheduleBirth(42, mother, father, true).ok().toOptional().orElseThrow();
                    var report = citizens.advanceDemography(42, event.dueDay(), 1, id -> true);
                    assertEquals(0, report.completed());
                    assertEquals(0, report.cancelled());
                    assertEquals(1, report.remaining());
                    assertEquals(before, citizens.count());
                }
            }
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void foundingAllocationFailurePreservesCompletedComponentsWithoutDuplicatingRows() throws IOException {
        var memory = memory();
        var staging = new MemoryBudget(WorldCitizenSession.checkpointMemoryBytes());
        try (var settlements = settlements(memory)) {
            for (int stage = 0; stage < 3; stage++) {
                var path = directory.resolve("founder-allocation-" + stage + ".lrct");
                try (var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.HEAP,
                        demographicArenaBytes(stage))) {
                    assertTrue(citizens.ensureInitialCrew(FIRST)
                            .isErrAnd(error -> error instanceof CitizenPopulation.AllocationRejected));
                    assertEquals(4, citizens.count());
                    assertTrue(citizens.ensureInitialCrew(FIRST).isErr());
                    assertEquals(4, citizens.count());
                    try (var checkpoint = citizens.prepareCheckpoint(staging).ok().toOptional().orElseThrow().toOptional().orElseThrow()) {
                        citizens.acknowledgeCheckpoint(checkpoint.write());
                    }
                    for (var row : CitizenArchiveFile.load(path)) {
                        assertEquals(stage >= 1, row.genome().isSome());
                        assertEquals(stage >= 2, row.life().isSome());
                        assertTrue(row.lineage().isNone());
                    }
                }
            }
        }
        assertEquals(0, staging.reservedBytes());
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void incompleteProfilesFutureBirthsAndUnknownAncestryAreExcluded() throws IOException {
        var memory = memory();
        var path = directory.resolve("incomplete-families.lrct");
        var mother = new UUID(0, 100);
        var father = new UUID(0, 101);
        var noGenome = new UUID(0, 102);
        var noLineage = new UUID(0, 103);
        var future = new UUID(0, 104);
        var orphan = new UUID(0, 105);
        var adult = new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, -25L * 365);
        var identity = new CitizenPopulation.Identity(noGenome, FIRST);
        var genome = CitizenGenetics.founder(42, noGenome);
        var rows = java.util.List.of(profileRow(mother, 3, CitizenLifeProfile.Sex.FEMALE),
                profileRow(father, 3, CitizenLifeProfile.Sex.MALE),
                new CitizenPosition.State(identity, none(), none(), some(adult), some(new CitizenLineage.Founder())),
                profileRow(noLineage, 2, CitizenLifeProfile.Sex.FEMALE),
                profileRow(new UUID(0, 106), 1, CitizenLifeProfile.Sex.FEMALE),
                new CitizenPosition.State(new CitizenPopulation.Identity(future, FIRST), none(), some(genome),
                        some(new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 1)), some(new CitizenLineage.Founder())),
                new CitizenPosition.State(new CitizenPopulation.Identity(orphan, FIRST), none(), some(genome), some(adult),
                        some(new CitizenLineage.Parents(new UUID(9, 1), new UUID(9, 2)))));
        var pending = io.github.f000nkkk.livingrealms.core.settlement.CitizenBirthEvent.schedule(FIRST, noGenome, father, 0);
        CitizenArchiveFile.saveSnapshot(path, new CitizenArchiveFile.Snapshot(rows, java.util.List.of(pending), 0));
        try (var settlements = settlements(memory);
                var citizens = WorldCitizenSession.open(path, settlements, memory, MemoryBackend.HEAP)) {
            assertTrue(citizens.appearance(new UUID(0, 106)).isNone());
            assertTrue(citizens.appearance(future).isNone());
            assertTrue(citizens.appearance(noGenome).isNone());
            assertTrue(citizens.birth(42, 0, new UUID(0, 900), noGenome, father, true)
                    .isErrAnd(WorldCitizenSession.BirthAdmission.INCOMPLETE_PARENT::equals));
            assertEquals(0, citizens.planFamilies(42, 32, (m, f) -> m.equals(orphan), id -> true).scheduled());
            assertEquals(1, citizens.advanceDemography(42, pending.dueDay(), 8, id -> true).cancelled());
            assertTrue(citizens.pendingBirths().isEmpty());
            assertEquals(0, citizens.planFamilies(42, 32, (m, f) -> m.equals(orphan), id -> true).scheduled());
            assertEquals(1, citizens.planFamilies(42, 32, (m, f) -> m.equals(mother), id -> true).scheduled());
            assertTrue(citizens.appearance(mother).isSome());
            assertTrue(citizens.appearance(noGenome).isNone());
            assertTrue(citizens.appearance(UNKNOWN).isNone());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void exhaustedArenaRetainsPartialCrewAndRetryDoesNotDuplicate() throws IOException {
        // Registry: 4 int columns + 1 byte column; locations: int + long.
        // One 32-row chunk: entity handle and four identity long columns.
        int chunkRows = 32;
        int registryBytes = WorldCitizenSession.CAPACITY * (5 * Integer.BYTES + Byte.BYTES + Long.BYTES);
        int arenaBytes = registryBytes + chunkRows * (Long.BYTES + (int) CitizenPopulation.SCHEMA.rowBytes());
        var memory = memory();
        try (var settlements = settlements(memory);
                var citizens = WorldCitizenSession.open(directory.resolve("citizens.lrct"), settlements, memory,
                        MemoryBackend.HEAP, arenaBytes)) {
            for (int index = 1; index < chunkRows; index++) {
                assertTrue(citizens.admit(new UUID(0, index), SECOND).isOk());
            }
            assertTrue(citizens.ensureInitialCrew(FIRST)
                    .isErrAnd(error -> error instanceof CitizenPopulation.AllocationRejected));
            assertEquals(chunkRows, citizens.count());
            assertEquals(1, citizens.countFor(FIRST));
            assertEquals(new CitizenWorldContracts.PlacementReport(0, 1),
                    citizens.placeUnassigned(FIRST, new BlockPoint(0, 64, 0), ignored -> CitizenSpawnSearch.Observation.CANDIDATE));
            assertTrue(citizens.positionedCitizens(FIRST).isEmpty());
            assertTrue(citizens.isDirty());
            assertTrue(citizens.ensureInitialCrew(FIRST)
                    .isErrAnd(error -> error instanceof CitizenPopulation.AllocationRejected));
            assertEquals(chunkRows, citizens.count());
            assertEquals(1, citizens.countFor(FIRST));
        }
        assertEquals(0, memory.reservedBytes());
    }
}
