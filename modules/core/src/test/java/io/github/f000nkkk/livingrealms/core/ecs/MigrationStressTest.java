package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class MigrationStressTest {

    private static final int CAPACITY = 64;
    private static final int REGISTRY_BYTES = 2048;
    private static final int TOTAL_BYTES = 8192;
    private static final int CHUNK_CAPACITY = 4;
    private static final int COMPONENTS = 3;
    private static final int STEPS = 5000;
    private static final long[] SEEDS = {42L, 9173L, 20261206L};

    private static NamespacedId id(int ordinal) {
        return new NamespacedId("livingrealms", "component" + ordinal);
    }

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        for (int i = 0; i < COMPONENTS; i++) {
            builder.register(new ComponentSchema(id(i), 1,
                    List.of(new ComponentField(new NamespacedId("livingrealms", "value"), ArenaColumnType.LONG))));
        }
        return builder.build(Revision.INITIAL);
    }

    private static final class Model {
        final long handle;
        final boolean[] present = new boolean[COMPONENTS];
        final long[] values = new long[COMPONENTS];

        Model(long handle) {
            this.handle = handle;
        }
    }

    private static final class InjectedFailure extends RuntimeException {}

    @Test
    void randomizedStructuralOperationsMatchIndependentModel() {
        for (var backend : MemoryBackend.values()) {
            for (long seed : SEEDS) {
                exercise(backend, seed);
            }
        }
    }

    private static void exercise(MemoryBackend backend, long seed) {
        var random = new Random(seed);
        var catalog = catalog();
        var empty = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of()));
        var budget = new MemoryBudget(TOTAL_BYTES);
        var live = new ArrayList<Model>();
        var retired = new ArrayList<Long>();
        var policy = new ChunkReclamationPolicy(3, 0, CAPACITY);
        int migrations = 0;
        int injected = 0;
        int created = 0;
        int destroyed = 0;
        try (var store = EcsStorage.openReclaimable(budget, backend, REGISTRY_BYTES, CAPACITY, catalog, TOTAL_BYTES)
                .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            for (int tick = 0; tick < STEPS; tick++) {
                store.maintainEmptyChunks(tick, policy);
                int operation = random.nextInt(8);
                if (live.isEmpty() || operation == 0) {
                    var result = store.tryCreateLocal(empty, CHUNK_CAPACITY);
                    long handle = result.unwrapOr(GenerationalSlots.NO_HANDLE);
                    if (handle != GenerationalSlots.NO_HANDLE) {
                        live.add(new Model(handle));
                        created++;
                    }
                } else {
                    int index = random.nextInt(live.size());
                    var model = live.get(index);
                    int component = random.nextInt(COMPONENTS);
                    switch (operation) {
                        case 1 -> {
                            assertTrue(store.destroyLocal(model.handle));
                            retired.add(model.handle);
                            live.remove(index);
                            destroyed++;
                        }
                        case 2, 3, 4 -> {
                            boolean add = operation != 4;
                            long oldAddress = store.locationOf(model.handle);
                            int oldCount = store.chunkCount();
                            long oldBytes = budget.reservedBytes();
                            var result = add
                                    ? store.addComponent(model.handle, component, CHUNK_CAPACITY)
                                    : store.removeComponent(model.handle, component, CHUNK_CAPACITY);
                            if (result.isErr()) {
                                assertEquals(oldAddress, store.locationOf(model.handle));
                                assertEquals(oldCount, store.chunkCount());
                                assertEquals(oldBytes, budget.reservedBytes());
                            } else {
                                boolean changed = model.present[component] != add;
                                assertEquals(changed ? RelocationStatus.MOVED : RelocationStatus.UNCHANGED,
                                        result.unwrapOrElse(error -> { throw new AssertionError(error); }));
                                if (changed) {
                                    model.present[component] = add;
                                    model.values[component] = 0;
                                    migrations++;
                                }
                            }
                        }
                        case 5 -> {
                            if (model.present[component]) {
                                long value = random.nextLong();
                                store.setLong(model.handle, component, 0, value);
                                model.values[component] = value;
                            }
                        }
                        case 6 -> {
                            long address = store.locationOf(model.handle);
                            int count = store.chunkCount();
                            long bytes = budget.reservedBytes();
                            boolean add = !model.present[component];
                            try {
                                // Allocation rejection is allowed; successful admission must reach the injected failure.
                                var result = store.changeComponent(model.handle, component, CHUNK_CAPACITY,
                                        add, () -> { throw new InjectedFailure(); });
                                assertTrue(result.isErr());
                            } catch (InjectedFailure expected) {
                                injected++;
                            }
                            assertEquals(address, store.locationOf(model.handle));
                            assertEquals(count, store.chunkCount());
                            assertEquals(bytes, budget.reservedBytes());
                        }
                        case 7 -> {
                            if (!retired.isEmpty()) {
                                long stale = retired.get(random.nextInt(retired.size()));
                                assertFalse(store.destroyLocal(stale));
                                assertEquals(RelocationStatus.ENTITY_NOT_FOUND,
                                        store.addComponent(stale, component, CHUNK_CAPACITY)
                                                .unwrapOrElse(error -> { throw new AssertionError(error); }));
                            }
                        }
                        default -> throw new AssertionError(operation);
                    }
                }
                verify(store, live, retired, budget);
            }
            for (var model : live) {
                assertTrue(store.destroyLocal(model.handle));
            }
            assertEquals(0, store.size());
            store.maintainEmptyChunks(STEPS + policy.idleTicks(), policy);
            assertEquals(0, store.chunkCount());
            assertEquals(REGISTRY_BYTES, budget.reservedBytes());
        }
        assertEquals(0, budget.reservedBytes());
        assertTrue(created > 100, "seed=" + seed);
        assertTrue(destroyed > 100, "seed=" + seed);
        assertTrue(migrations > 100, "seed=" + seed);
        assertTrue(injected > 100, "seed=" + seed);
    }

    private static void verify(EcsStorage store, List<Model> live, List<Long> retired, MemoryBudget budget) {
        assertEquals(live.size(), store.size());
        var addresses = new HashSet<Long>();
        for (var model : live) {
            assertTrue(store.isLiveLocal(model.handle));
            long address = store.locationOf(model.handle);
            assertTrue(address != EntityLocationIndex.ABSENT);
            assertTrue(addresses.add(address), "Duplicate entity location");
            assertTrue(EntityLocationIndex.row(address) < CHUNK_CAPACITY);
            for (int component = 0; component < COMPONENTS; component++) {
                assertEquals(model.present[component], store.hasComponent(model.handle, component));
                if (model.present[component]) {
                    assertEquals(model.values[component], store.getLong(model.handle, component, 0));
                }
            }
        }
        if (!retired.isEmpty()) {
            long stale = retired.getLast();
            assertFalse(store.isLiveLocal(stale));
            assertEquals(EntityLocationIndex.ABSENT, store.locationOf(stale));
        }
        assertTrue(store.chunkCount() <= CAPACITY);
        assertTrue(budget.reservedBytes() >= REGISTRY_BYTES);
        assertTrue(budget.reservedBytes() <= TOTAL_BYTES);
    }
}
