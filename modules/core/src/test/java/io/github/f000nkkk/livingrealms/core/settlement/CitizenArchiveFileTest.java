package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.CRC32C;

import io.github.f000nkkk.livingrealms.core.ecs.ArchetypeLayout;
import io.github.f000nkkk.livingrealms.core.ecs.ArchetypeSignature;
import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EcsStorage;
import io.github.f000nkkk.livingrealms.core.ecs.EntityRef;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;

final class CitizenArchiveFileTest {

    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final UUID SETTLEMENT = new UUID(7, 11);
    private static final UUID UNKNOWN = new UUID(13, 17);
    private static final CitizenPopulation.Identity FIRST = new CitizenPopulation.Identity(new UUID(19, 23), SETTLEMENT);
    private static final CitizenPopulation.Identity SECOND = new CitizenPopulation.Identity(new UUID(29, 31), SETTLEMENT);
    private static final int ARENA_BYTES = 65536;
    private static final int HEADER_BYTES = 3 * Integer.BYTES;
    private static final int RECORD_BYTES = 4 * Long.BYTES + 5 * Byte.BYTES;

    @TempDir
    Path directory;

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        assertTrue(builder.register(CitizenPopulation.SCHEMA).isOk());
        assertTrue(builder.register(CitizenPosition.SCHEMA).isOk());
        return builder.build(Revision.INITIAL);
    }

    private static List<CitizenPosition.State> states(List<CitizenPopulation.Identity> identities) {
        return identities.stream().map(identity -> new CitizenPosition.State(identity, none())).toList();
    }

    private static SettlementRegistry settlements() {
        var registry = SettlementRegistry.create(Map.of(WORLD, new Cuboid(new BlockPoint(-100, -64, -100),
                new BlockPoint(100, 319, 100))), 1, new MemoryBudget(65536)).ok().toOptional().orElseThrow();
        assertTrue(registry.found(SETTLEMENT, UNKNOWN, WORLD, new BlockPoint(0, 64, 0)).isOk());
        return registry;
    }

    @Test
    void snapshotAndFileRoundTripRestoresStableIdentityNotOldHandles() throws IOException {
        var path = directory.resolve("citizens.lrct");
        for (var backend : MemoryBackend.values()) {
            var catalog = catalog();
            var budget = new MemoryBudget(ARENA_BYTES);
            EntityRef previous;
            List<CitizenPopulation.Identity> detached;
            try (var settlements = settlements()) {
                try (var store = EcsStorage.open(budget, backend, ARENA_BYTES, 4, catalog).ok().toOptional().orElseThrow()) {
                    var population = new CitizenPopulation(store, catalog);
                    assertEquals(List.of(), population.snapshot().ok().toOptional().orElseThrow());
                    assertTrue(population.admit(settlements, SECOND.citizen(), SETTLEMENT).isOk());
                    previous = population.admit(settlements, FIRST.citizen(), SETTLEMENT).ok().toOptional().orElseThrow();
                    detached = population.snapshot().ok().toOptional().orElseThrow();
                    assertEquals(List.of(FIRST, SECOND), detached);
                    assertThrows(UnsupportedOperationException.class, detached::clear);
                }
                assertEquals(0, budget.reservedBytes());
                CitizenArchiveFile.save(path, states(detached));
                assertEquals(HEADER_BYTES + 2 * RECORD_BYTES + Long.BYTES + 2 * Integer.BYTES, Files.size(path));
                assertEquals(states(detached), CitizenArchiveFile.load(path));
                try (var restored = CitizenArchiveFile.restore(CitizenArchiveFile.load(path), settlements, budget,
                        backend, ARENA_BYTES, 4, catalog).ok().toOptional().orElseThrow()) {
                    var population = new CitizenPopulation(restored, catalog);
                    assertEquals(detached, population.snapshot().ok().toOptional().orElseThrow());
                    assertTrue(population.identity(previous).isNone());
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void rejectsCorruptionVersionSizeDuplicateAndTrailingDataWithoutReset() throws IOException {
        var path = directory.resolve("citizens.lrct");
        assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
        CitizenArchiveFile.save(path, List.of());
        assertTrue(CitizenArchiveFile.load(path).isEmpty());
        CitizenArchiveFile.save(path, states(List.of(FIRST, SECOND)));
        byte[] valid = Files.readAllBytes(path);
        assertEquals(8, ByteBuffer.wrap(valid).getInt(Integer.BYTES));
        byte[] legacy = valid.clone();
        ByteBuffer.wrap(legacy).putInt(Integer.BYTES, 2);
        Files.write(path, legacy);
        assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
        Files.write(path, valid);
        assertThrows(IOException.class, () -> CitizenArchiveFile.save(path, states(List.of(FIRST, FIRST))));
        assertThrows(IOException.class, () -> CitizenArchiveFile.save(path,
                states(Collections.nCopies(CitizenPopulation.MAX_ADMISSION_ROWS + 1, FIRST))));
        assertArrayEquals(valid, Files.readAllBytes(path));
        for (int offset : new int[]{0, Integer.BYTES, valid.length - 1}) {
            byte[] broken = valid.clone();
            broken[offset] ^= 1;
            Files.write(path, broken);
            assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
        }
        for (int count : new int[]{-1, CitizenPopulation.MAX_ADMISSION_ROWS + 1}) {
            byte[] broken = valid.clone();
            ByteBuffer.wrap(broken).putInt(2 * Integer.BYTES, count);
            Files.write(path, broken);
            assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
        }
        byte[] duplicate = valid.clone();
        System.arraycopy(duplicate, HEADER_BYTES, duplicate, HEADER_BYTES + RECORD_BYTES, RECORD_BYTES);
        var crc = new CRC32C();
        crc.update(duplicate, 0, duplicate.length - Integer.BYTES);
        ByteBuffer.wrap(duplicate).putInt(duplicate.length - Integer.BYTES, (int) crc.getValue());
        Files.write(path, duplicate);
        assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
        Files.write(path, java.util.Arrays.copyOf(valid, valid.length + 1));
        assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
        Files.write(path, java.util.Arrays.copyOf(valid, valid.length - 1));
        assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
        var exact = new ArrayList<CitizenPopulation.Identity>();
        for (int index = 0; index < CitizenPopulation.MAX_ADMISSION_ROWS; index++) {
            exact.add(new CitizenPopulation.Identity(new UUID(19, index), SETTLEMENT));
        }
        CitizenArchiveFile.save(path, states(exact));
        assertEquals(states(exact), CitizenArchiveFile.load(path));
    }

    @Test
    void failedRestoreClosesStagedStorageAndNeverPublishesPartialCitizens() {
        var catalog = catalog();
        var budget = new MemoryBudget(ARENA_BYTES);
        try (var settlements = settlements()) {
            for (var bad : List.of(List.of(FIRST, FIRST),
                    List.of(FIRST, new CitizenPopulation.Identity(SECOND.citizen(), UNKNOWN)))) {
                assertTrue(CitizenArchiveFile.restore(states(bad), settlements, budget, MemoryBackend.HEAP,
                        ARENA_BYTES, 4, catalog).isErrAnd(error -> error instanceof CitizenArchiveFile.CitizenRejected));
                assertEquals(0, budget.reservedBytes());
            }
            assertTrue(CitizenArchiveFile.restore(states(List.of(FIRST, SECOND)), settlements, budget, MemoryBackend.HEAP,
                    ARENA_BYTES, 1, catalog).isErrAnd(error -> error.equals(
                            new CitizenArchiveFile.CitizenRejected(CitizenPopulation.Admission.CAPACITY))));
            assertEquals(0, budget.reservedBytes());
            assertTrue(CitizenArchiveFile.restore(states(Collections.nCopies(CitizenPopulation.MAX_ADMISSION_ROWS + 1, FIRST)),
                    settlements, budget, MemoryBackend.HEAP, ARENA_BYTES, 4, catalog)
                    .isErrAnd(error -> error.equals(new CitizenArchiveFile.CitizenRejected(CitizenPopulation.Admission.CAPACITY))));
            assertTrue(CitizenArchiveFile.restore(states(List.of(FIRST)), settlements, new MemoryBudget(0), MemoryBackend.HEAP,
                    ARENA_BYTES, 4, catalog).isErrAnd(error -> error instanceof CitizenArchiveFile.MemoryRejected));
            assertEquals(0, budget.reservedBytes());
            try (var store = CitizenArchiveFile.restore(List.of(), settlements, budget, MemoryBackend.HEAP,
                    ARENA_BYTES, 4, catalog).ok().toOptional().orElseThrow()) {
                assertEquals(0, store.size());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void exactCapacityRestoresAndUniqueOversizedSavePreservesPreviousArchive() throws IOException {
        var path = directory.resolve("capacity.lrct");
        var budget = new MemoryBudget(ARENA_BYTES);
        var catalog = catalog();
        int limit = CitizenPopulation.MAX_ADMISSION_ROWS;
        var identities = new ArrayList<CitizenPopulation.Identity>();
        for (int index = 0; index < limit; index++) {
            identities.add(new CitizenPopulation.Identity(new UUID(19, index), SETTLEMENT));
        }
        var exact = states(identities);
        CitizenArchiveFile.save(path, exact);
        byte[] previous = Files.readAllBytes(path);
        identities.add(new CitizenPopulation.Identity(new UUID(19, limit), SETTLEMENT));
        var oversized = states(identities);
        var failure = assertThrows(IOException.class, () -> CitizenArchiveFile.save(path, oversized));
        assertEquals("Invalid citizen archive record count", failure.getMessage());
        assertArrayEquals(previous, Files.readAllBytes(path));
        assertEquals(exact, CitizenArchiveFile.load(path));
        try (var settlements = settlements()) {
            try (var store = CitizenArchiveFile.restore(exact, settlements, budget, MemoryBackend.HEAP,
                    ARENA_BYTES, limit, catalog).ok().toOptional().orElseThrow()) {
                assertEquals(limit, store.size());
                assertEquals(exact, new CitizenPosition(store, catalog).snapshot().ok().toOptional().orElseThrow());
                assertEquals(exact.stream().map(CitizenPosition.State::identity).toList(),
                        new CitizenPopulation(store, catalog).snapshot().ok().toOptional().orElseThrow());
            }
            assertEquals(0, budget.reservedBytes());
            assertEquals(new CitizenArchiveFile.CitizenRejected(CitizenPopulation.Admission.CAPACITY),
                    CitizenArchiveFile.restore(oversized, settlements, budget, MemoryBackend.HEAP,
                            ARENA_BYTES, limit + 1, catalog).err().toOptional().orElseThrow());
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void geneticArchiveRoundTripPreservesZeroAndMissingGenomes() throws IOException {
        var builder = new ComponentTypeRegistry.Builder();
        assertTrue(builder.register(CitizenPopulation.SCHEMA).isOk());
        assertTrue(builder.register(CitizenPosition.SCHEMA).isOk());
        assertTrue(builder.register(CitizenGenomeStorage.SCHEMA).isOk());
        assertTrue(builder.register(CitizenLifeStorage.SCHEMA).isOk());
        assertTrue(builder.register(CitizenLineageStorage.SCHEMA).isOk());
        var catalog = builder.build(Revision.INITIAL);
        var path = directory.resolve("genetics.lrct");
        var zero = new CitizenGenetics.Genome(0);
        var states = List.of(new CitizenPosition.State(FIRST, none(),
                io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(zero),
                io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, -9000)),
                io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(new CitizenLineage.Founder())),
                new CitizenPosition.State(SECOND, none()));
        CitizenArchiveFile.save(path, states);
        assertEquals(8, ByteBuffer.wrap(Files.readAllBytes(path)).getInt(Integer.BYTES));
        assertEquals(states, CitizenArchiveFile.load(path));
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(ARENA_BYTES);
            try (var settlements = settlements();
                    var store = CitizenArchiveFile.restore(CitizenArchiveFile.load(path), settlements, budget,
                            backend, ARENA_BYTES, 4, catalog).ok().toOptional().orElseThrow()) {
                assertEquals(states, new CitizenPosition(store, catalog).snapshot().ok().toOptional().orElseThrow());
            }
            assertEquals(0, budget.reservedBytes());
        }
        byte[] invalid = Files.readAllBytes(path);
        invalid[HEADER_BYTES + RECORD_BYTES - 4] = 2;
        Files.write(path, invalid);
        assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
    }

    @Test
    void combinedCheckpointRoundTripRejectsInconsistentPendingBirths() throws IOException {
        var path = directory.resolve("demography.lrct");
        var citizens = states(List.of(FIRST, SECOND));
        var birth = CitizenBirthEvent.schedule(SETTLEMENT, FIRST.citizen(), SECOND.citizen(), 42);
        var snapshot = new CitizenArchiveFile.Snapshot(citizens, List.of(birth), 42);
        CitizenArchiveFile.saveSnapshot(path, snapshot);
        assertEquals(snapshot, CitizenArchiveFile.loadSnapshot(path));
        byte[] valid = Files.readAllBytes(path);
        assertThrows(IOException.class, () -> CitizenArchiveFile.saveSnapshot(path,
                new CitizenArchiveFile.Snapshot(citizens, List.of(birth), 41)));
        assertThrows(IOException.class, () -> CitizenArchiveFile.saveSnapshot(path,
                new CitizenArchiveFile.Snapshot(states(List.of(FIRST)), List.of(birth), 42)));
        assertThrows(IOException.class, () -> CitizenArchiveFile.saveSnapshot(path,
                new CitizenArchiveFile.Snapshot(citizens, List.of(birth, birth), 42)));
        assertThrows(IOException.class, () -> CitizenArchiveFile.saveSnapshot(path,
                new CitizenArchiveFile.Snapshot(citizens, List.of(), -1)));
        assertArrayEquals(valid, Files.readAllBytes(path));
    }

    @Test
    void combinedArchivePreservesExactCapacityAndRejectsOvercommittedReservations() throws IOException {
        var path = directory.resolve("reserved.lrct");
        var identities = new java.util.ArrayList<CitizenPopulation.Identity>();
        identities.add(FIRST);
        identities.add(SECOND);
        for (int index = 2; index < CitizenPopulation.MAX_ADMISSION_ROWS - 1; index++) {
            identities.add(new CitizenPopulation.Identity(new UUID(0, 1000 + index), SETTLEMENT));
        }
        var birth = CitizenBirthEvent.schedule(SETTLEMENT, FIRST.citizen(), SECOND.citizen(), 0);
        var exact = new CitizenArchiveFile.Snapshot(states(identities), List.of(birth), 0);
        CitizenArchiveFile.saveSnapshot(path, exact);
        assertEquals(exact, CitizenArchiveFile.loadSnapshot(path));
        var valid = Files.readAllBytes(path);
        identities.add(new CitizenPopulation.Identity(new UUID(0, 9000), SETTLEMENT));
        assertThrows(IOException.class, () -> CitizenArchiveFile.saveSnapshot(path,
                new CitizenArchiveFile.Snapshot(states(identities), List.of(birth), 0)));
        assertArrayEquals(valid, Files.readAllBytes(path));
    }

    @Test
    void snapshotRejectsExternallyOverfilledPartition() {
        var catalog = catalog();
        var budget = new MemoryBudget(ARENA_BYTES);
        int count = CitizenPopulation.MAX_ADMISSION_ROWS + 1;
        try (var store = EcsStorage.open(budget, MemoryBackend.HEAP, ARENA_BYTES, count, catalog)
                .ok().toOptional().orElseThrow()) {
            var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(CitizenPopulation.SCHEMA.id())));
            for (int index = 0; index < count; index++) {
                assertTrue(store.tryCreateLocal(layout, count).isOk());
            }
            assertEquals(count, store.size());
            assertTrue(new CitizenPopulation(store, catalog).snapshot().isErrAnd(CitizenPopulation.Admission.CAPACITY::equals));
        }
        assertEquals(0, budget.reservedBytes());
    }
}
