package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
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
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenStateArchiveTest {

    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final UUID SETTLEMENT = new UUID(7, 11);
    private static final UUID FOUNDER = new UUID(13, 17);
    private static final CitizenPopulation.Identity FIRST = new CitizenPopulation.Identity(new UUID(19, 23), SETTLEMENT);
    private static final CitizenPopulation.Identity SECOND = new CitizenPopulation.Identity(new UUID(29, 31), SETTLEMENT);
    private static final BlockPoint ORIGIN = new BlockPoint(0, 0, 0);
    private static final BlockPoint EDGE = new BlockPoint(-16, -64, 16);
    private static final CitizenPosition.State PLACED = new CitizenPosition.State(FIRST, some(EDGE));
    private static final CitizenPosition.State UNPLACED = new CitizenPosition.State(SECOND, none());
    private static final int ARENA_BYTES = 65536;
    private static final int ENVELOPE_BYTES = 5 * Integer.BYTES + Long.BYTES;
    private static final int FLAG_OFFSET = 3 * Integer.BYTES + 4 * Long.BYTES;
    // The current format writes an optional-skills flag even when no skills are stored.
    private static final int PLACED_BYTES = 4 * Long.BYTES + 5 * Byte.BYTES + 3 * Integer.BYTES + Short.BYTES;
    private static final int UNPLACED_BYTES = 4 * Long.BYTES + 5 * Byte.BYTES;

    @TempDir
    Path directory;

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        assertTrue(builder.register(CitizenPopulation.SCHEMA).isOk());
        assertTrue(builder.register(CitizenPosition.SCHEMA).isOk());
        return builder.build(Revision.INITIAL);
    }

    private static SettlementRegistry settlements() {
        var result = SettlementRegistry.create(Map.of(WORLD, new Cuboid(new BlockPoint(-100, -64, -100),
                new BlockPoint(100, 319, 100))), 1, new MemoryBudget(65536));
        var registry = result.ok().toOptional().orElseThrow();
        assertTrue(registry.found(SETTLEMENT, FOUNDER, WORLD, new BlockPoint(0, 64, 0)).isOk());
        return registry;
    }

    @Test
    void mixedSnapshotRoundTripPreservesPositionAndAbsenceAcrossBackends() throws IOException {
        var path = directory.resolve("citizens.lrct");
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(ARENA_BYTES);
            var catalog = catalog();
            try (var settlements = settlements()) {
                try (var store = EcsStorage.open(budget, backend, ARENA_BYTES, 4, catalog).ok().toOptional().orElseThrow()) {
                    var population = new CitizenPopulation(store, catalog);
                    var positions = new CitizenPosition(store, catalog);
                    assertEquals(List.of(), positions.snapshot().ok().toOptional().orElseThrow());
                    assertTrue(population.admit(settlements, SECOND.citizen(), SETTLEMENT).isOk());
                    var first = population.admit(settlements, FIRST.citizen(), SETTLEMENT).ok().toOptional().orElseThrow();
                    assertTrue(positions.place(settlements, first, WORLD, EDGE).isOk());
                    var snapshot = positions.snapshot().ok().toOptional().orElseThrow();
                    assertEquals(List.of(PLACED, UNPLACED), snapshot);
                    assertThrows(UnsupportedOperationException.class, snapshot::clear);
                    assertTrue(positions.place(settlements, first, WORLD, ORIGIN).isOk());
                    assertEquals(List.of(PLACED, UNPLACED), snapshot);
                    CitizenArchiveFile.save(path, snapshot);
                }
                assertEquals(0, budget.reservedBytes());
                assertEquals(ENVELOPE_BYTES + PLACED_BYTES + UNPLACED_BYTES, Files.size(path));
                var states = CitizenArchiveFile.load(path);
                assertEquals(List.of(PLACED, UNPLACED), states);
                try (var restored = CitizenArchiveFile.restore(states, settlements, budget, backend,
                        ARENA_BYTES, 4, catalog).ok().toOptional().orElseThrow()) {
                    assertEquals(states, new CitizenPosition(restored, catalog).snapshot().ok().toOptional().orElseThrow());
                    assertEquals(List.of(FIRST, SECOND), new CitizenPopulation(restored, catalog)
                            .snapshot().ok().toOptional().orElseThrow());
                }
                assertEquals(0, budget.reservedBytes());
            }
        }
    }

    @Test
    void fractionalRestRoundTripsThroughTheCheckpointAndEcs() throws IOException {
        var path = directory.resolve("fractional.lrct");
        var state = new CitizenPosition.State(FIRST, some(ORIGIN), none(), none(), none(), 512);
        assertEquals(ORIGIN.y() + .5, state.rest().toOptional().orElseThrow().feet().y());
        assertTrue(UNPLACED.rest().isNone());
        assertThrows(IllegalArgumentException.class,
                () -> new CitizenPosition.State(FIRST, none(), none(), none(), none(), 1));
        assertThrows(IllegalArgumentException.class, () -> new CitizenPosition.Rest(ORIGIN, -1));
        assertThrows(IllegalArgumentException.class, () -> new CitizenPosition.Rest(ORIGIN, 1024));
        CitizenArchiveFile.save(path, List.of(state));
        var loaded = CitizenArchiveFile.load(path);
        assertEquals(List.of(state), loaded);
        var budget = new MemoryBudget(ARENA_BYTES);
        var catalog = catalog();
        try (var settlements = settlements();
             var store = CitizenArchiveFile.restore(loaded, settlements, budget, MemoryBackend.HEAP,
                     ARENA_BYTES, 4, catalog).ok().toOptional().orElseThrow()) {
            var positions = new CitizenPosition(store, catalog);
            var ref = new CitizenPopulation(store, catalog).referenceFor(FIRST.citizen()).toOptional().orElseThrow();
            assertEquals(state.rest(), positions.rest(ref));
            assertTrue(positions.place(settlements, ref, WORLD, ORIGIN).isOk());
            assertEquals(0, positions.rest(ref).toOptional().orElseThrow().offset());
        }
        assertEquals(0, budget.reservedBytes());

        byte[] invalid = Files.readAllBytes(path);
        ByteBuffer.wrap(invalid).putShort(FLAG_OFFSET + 1 + 3 * Integer.BYTES, (short) 1024);
        var checksum = new CRC32C();
        checksum.update(invalid, 0, invalid.length - Integer.BYTES);
        ByteBuffer.wrap(invalid).putInt(invalid.length - Integer.BYTES, (int) checksum.getValue());
        Files.write(path, invalid);
        assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
        assertArrayEquals(invalid, Files.readAllBytes(path));
    }

    @Test
    void obsoleteAndUnknownVersionsRefuseWithoutRewriting() throws IOException {
        var path = directory.resolve("citizens.lrct");
        CitizenArchiveFile.save(path, List.of(UNPLACED));
        var valid = Files.readAllBytes(path);
        for (int version : new int[]{1, 3, 6}) {
            var bytes = valid.clone();
            ByteBuffer.wrap(bytes).putInt(Integer.BYTES, version);
            Files.write(path, bytes);
            assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
            assertArrayEquals(bytes, Files.readAllBytes(path));
        }
        assertThrows(NullPointerException.class, () -> new CitizenPosition.State(null, none()));
        assertThrows(NullPointerException.class, () -> new CitizenPosition.State(FIRST, null));
    }

    @Test
    void malformedPositionAndMaximumArchiveBoundary() throws IOException {
        var path = directory.resolve("citizens.lrct");
        CitizenArchiveFile.save(path, List.of(PLACED));
        byte[] valid = Files.readAllBytes(path);
        assertThrows(IOException.class, () -> CitizenArchiveFile.save(path, List.of(PLACED, PLACED)));
        assertThrows(IOException.class, () -> CitizenArchiveFile.save(path,
                Collections.nCopies(CitizenPopulation.MAX_ADMISSION_ROWS + 1, PLACED)));
        assertArrayEquals(valid, Files.readAllBytes(path));
        byte[] invalid = valid.clone();
        invalid[FLAG_OFFSET] = 2;
        var checksum = new CRC32C();
        checksum.update(invalid, 0, invalid.length - Integer.BYTES);
        ByteBuffer.wrap(invalid).putInt(invalid.length - Integer.BYTES, (int) checksum.getValue());
        Files.write(path, invalid);
        assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
        byte[] corrupted = valid.clone();
        corrupted[FLAG_OFFSET + 1] ^= 1;
        Files.write(path, corrupted);
        assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
        Files.write(path, Arrays.copyOf(valid, FLAG_OFFSET + 2));
        assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
        var exact = new ArrayList<CitizenPosition.State>();
        for (int index = 0; index < CitizenPopulation.MAX_ADMISSION_ROWS; index++) {
            exact.add(new CitizenPosition.State(new CitizenPopulation.Identity(new UUID(19, index), SETTLEMENT), some(ORIGIN)));
        }
        CitizenArchiveFile.save(path, exact);
        assertEquals(ENVELOPE_BYTES + (long) PLACED_BYTES * exact.size(), Files.size(path));
        assertEquals(exact, CitizenArchiveFile.load(path));
    }

    @Test
    void badPositionOrAllocationRefusalRollsBackWholeStore() {
        var catalog = catalog();
        var budget = new MemoryBudget(ARENA_BYTES);
        try (var settlements = settlements()) {
            var outside = new CitizenPosition.State(SECOND, some(new BlockPoint(80, 64, 0)));
            assertTrue(CitizenArchiveFile.restore(List.of(PLACED, outside), settlements, budget,
                    MemoryBackend.HEAP, ARENA_BYTES, 4, catalog).isErrAnd(error -> error.equals(
                            new CitizenArchiveFile.PositionRejected(CitizenPosition.Admission.OUTSIDE_TERRITORY))));
            assertEquals(0, budget.reservedBytes());
            assertTrue(CitizenArchiveFile.restore(List.of(PLACED), settlements, budget, MemoryBackend.HEAP,
                    80, 1, catalog).isErrAnd(error -> error instanceof CitizenArchiveFile.PositionRejected(var failure)
                            && failure instanceof CitizenPosition.AllocationRejected));
            assertEquals(0, budget.reservedBytes());
            assertTrue(CitizenArchiveFile.restore(Collections.nCopies(CitizenPopulation.MAX_ADMISSION_ROWS + 1, PLACED),
                    settlements, budget, MemoryBackend.HEAP, ARENA_BYTES, 4, catalog)
                    .isErrAnd(error -> error.equals(new CitizenArchiveFile.CitizenRejected(CitizenPopulation.Admission.CAPACITY))));
            assertEquals(0, budget.reservedBytes());
            var missing = new ComponentTypeRegistry.Builder();
            assertTrue(missing.register(CitizenPopulation.SCHEMA).isOk());
            assertThrows(IllegalArgumentException.class, () -> CitizenArchiveFile.restore(List.of(PLACED),
                    settlements, budget, MemoryBackend.HEAP, ARENA_BYTES, 4, missing.build(Revision.INITIAL)));
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void stateSnapshotRejectsOverfilledPartition() {
        var catalog = catalog();
        var budget = new MemoryBudget(ARENA_BYTES);
        int count = CitizenPopulation.MAX_ADMISSION_ROWS + 1;
        try (var store = EcsStorage.open(budget, MemoryBackend.HEAP, ARENA_BYTES, count, catalog)
                .ok().toOptional().orElseThrow()) {
            var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(CitizenPopulation.SCHEMA.id())));
            for (int index = 0; index < count; index++) {
                assertTrue(store.tryCreateLocal(layout, count).isOk());
            }
            assertTrue(new CitizenPosition(store, catalog).snapshot().isErrAnd(CitizenPopulation.Admission.CAPACITY::equals));
        }
        assertEquals(0, budget.reservedBytes());
    }
}
