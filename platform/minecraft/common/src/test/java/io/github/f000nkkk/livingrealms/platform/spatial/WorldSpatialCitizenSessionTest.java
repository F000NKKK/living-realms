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
