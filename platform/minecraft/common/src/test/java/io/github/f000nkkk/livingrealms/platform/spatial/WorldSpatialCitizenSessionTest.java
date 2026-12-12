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
                var first = WorldCitizenSession.initialIdentity(HOME, 0);
                var second = WorldCitizenSession.initialIdentity(HOME, 1);
                var west = new BlockPoint(-1, 64, 0);
                var east = new BlockPoint(0, 64, 0);
                var appearances = new java.util.HashMap<UUID, CitizenAppearance>();
                try (var session = WorldSpatialCitizenSession.open(file, settlements, budget, backend, config(8))) {
                    assertEquals(4, session.ensureInitialCrew(HOME).ok().toOptional().orElseThrow());
                    assertEquals(4, session.count());
                    for (int i = 0; i < 4; i++) {
                        var id = WorldCitizenSession.initialIdentity(HOME, i);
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
                var mother = WorldCitizenSession.initialIdentity(HOME, 0);
                var father = WorldCitizenSession.initialIdentity(HOME, 2);
                var otherFather = WorldCitizenSession.initialIdentity(HOME, 3);
                var sufficient = new WorldCitizenSession.ResourceObservation(true, 1000, 5);
                var unknown = new WorldCitizenSession.ResourceObservation(false, 1000, 5);
                var noFood = new WorldCitizenSession.ResourceObservation(true, 0, 5);
                var noBeds = new WorldCitizenSession.ResourceObservation(true, 1000, 4);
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
                    session.advanceDemography(123, event.dueDay() + WorldCitizenSession.BIRTH_COOLDOWN_DAYS, 0, id -> true);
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
}
