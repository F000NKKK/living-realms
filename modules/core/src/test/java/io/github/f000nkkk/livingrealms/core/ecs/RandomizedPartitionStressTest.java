package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fixed-seed state-machine stress test, independent of registry slot assignment. */
final class RandomizedPartitionStressTest {

    private static final int NAME_COUNT = 8;
    private static final int DIRECTORY_CAPACITY = 5;
    private static final int ENTITY_CAPACITY = 8;
    private static final int CHUNK_CAPACITY = 4;
    private static final int DIRECTORY_BYTES = 512;
    private static final int REGISTRY_BYTES = 1024;
    private static final int STORE_LIMIT = 8192;
    private static final long ROOT_BYTES = DIRECTORY_BYTES + (long) DIRECTORY_CAPACITY * STORE_LIMIT;
    private static final int STEPS = 2000;
    private static final long[] SEEDS = {17L, 20261206L, 100000L};
    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");

    private enum Operation { REGISTER, OPEN, REJECT_OPEN, DRAIN, CLOSE, UNREGISTER, CREATE, DESTROY, MIGRATE, WRITE }

    private record Citizen(EntityRef ref, int value) {}

    private static final class Slot {
        final NamespacedId name;
        final List<Citizen> citizens = new ArrayList<>();
        PartitionRef ref;
        EcsStorage store;
        PartitionState state;

        Slot(int index) {
            name = new NamespacedId("livingrealms", "p" + index);
        }
    }

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(DATA, 1, List.of(
                new ComponentField(new NamespacedId("livingrealms", "value"), ArenaColumnType.INT))));
        return builder.build(Revision.INITIAL);
    }

    @Test
    void randomLifecycleAndEntityOperationsAgreeWithIndependentModel() {
        for (var backend : MemoryBackend.values()) {
            for (long seed : SEEDS) {
                try (var scenario = new Scenario(backend, seed)) {
                    scenario.run();
                }
            }
        }
    }

    private static final class Scenario implements AutoCloseable {
        private final Random random;
        private final MemoryBackend backend;
        private final long seed;
        private final MemoryBudget memory = new MemoryBudget(ROOT_BYTES);
        private final MemoryScope scope;
        private final PartitionRegistry registry;
        private final ComponentTypeRegistry catalog = catalog();
        private final ArchetypeLayout layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(DATA)));
        private final Slot[] slots = new Slot[NAME_COUNT];
        private final List<PartitionRef> stalePartitions = new ArrayList<>();
        private final List<EntityRef> staleEntities = new ArrayList<>();
        private final int[] successes = new int[Operation.values().length];

        Scenario(MemoryBackend backend, long seed) {
            this.backend = backend;
            this.seed = seed;
            random = new Random(seed);
            scope = new MemoryScope(memory, backend);
            var arena = scope.allocateArena(DIRECTORY_BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            registry = PartitionRegistry.allocate(arena, DIRECTORY_CAPACITY)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            Arrays.setAll(slots, Slot::new);
        }

        void run() {
            for (int step = 0; step < STEPS; step++) {
                var operations = Operation.values();
                var operation = operations[random.nextInt(operations.length)];
                var slot = slots[random.nextInt(slots.length)];
                try {
                    if (execute(operation, slot)) {
                        successes[operation.ordinal()]++;
                    }
                    verify();
                } catch (AssertionError | RuntimeException failure) {
                    throw new AssertionError("backend=" + backend + ", seed=" + seed
                            + ", step=" + step + ", operation=" + operation + ", partition=" + slot.name, failure);
                }
            }
            for (var operation : Operation.values()) {
                assertTrue(successes[operation.ordinal()] > 0,
                        () -> "Unexercised operation " + operation + " at seed " + seed);
            }
        }

        private boolean execute(Operation operation, Slot slot) {
            return switch (operation) {
                case REGISTER -> register(slot);
                case OPEN -> open(slot, false);
                case REJECT_OPEN -> open(slot, true);
                case DRAIN -> drain(slot);
                case CLOSE -> closeStorage(slot);
                case UNREGISTER -> unregister(slot);
                case CREATE -> create(slot);
                case DESTROY -> destroy(slot);
                case MIGRATE -> migrationAttempt(slot);
                case WRITE -> write(slot);
            };
        }

        private boolean register(Slot slot) {
            if (slot.ref != null) {
                assertEquals(err(PartitionRegistrationError.DUPLICATE_NAME), registry.register(slot.name));
                return false;
            }
            long count = Arrays.stream(slots).filter(value -> value.ref != null).count();
            if (count == DIRECTORY_CAPACITY) {
                assertEquals(err(PartitionRegistrationError.CAPACITY_EXHAUSTED), registry.register(slot.name));
                return false;
            }
            slot.ref = registry.register(slot.name).unwrapOrElse(error -> { throw new AssertionError(error); });
            slot.state = PartitionState.REGISTERED;
            return true;
        }

        private boolean open(Slot slot, boolean reject) {
            if (slot.state != PartitionState.REGISTERED) {
                return false;
            }
            long before = memory.reservedBytes();
            var result = registry.openStorage(slot.ref, memory, backend, REGISTRY_BYTES, ENTITY_CAPACITY,
                    catalog, reject ? REGISTRY_BYTES - 1 : STORE_LIMIT);
            if (reject) {
                assertTrue(result.isErr());
                assertEquals(before, memory.reservedBytes());
                assertTrue(registry.storage(slot.ref).isNone());
            } else {
                slot.store = result.unwrapOrElse(error -> { throw new AssertionError(error); });
                slot.state = PartitionState.ACTIVE;
                assertEquals(before + REGISTRY_BYTES, memory.reservedBytes());
            }
            return true;
        }

        private boolean drain(Slot slot) {
            if (slot.store == null) {
                if (slot.ref != null) {
                    assertFalse(registry.beginDrain(slot.ref));
                }
                return false;
            }
            assertTrue(registry.beginDrain(slot.ref));
            slot.state = PartitionState.DRAINING;
            assertTrue(registry.pollDrain(slot.ref));
            return true;
        }

        private boolean closeStorage(Slot slot) {
            if (slot.store == null) {
                if (slot.ref != null) {
                    assertFalse(registry.closeStorage(slot.ref));
                }
                return false;
            }
            if (!slot.citizens.isEmpty()) {
                long before = memory.reservedBytes();
                assertThrows(IllegalStateException.class, () -> registry.closeStorage(slot.ref));
                assertEquals(before, memory.reservedBytes());
                return false;
            }
            var old = slot.store;
            long before = memory.reservedBytes();
            assertTrue(registry.closeStorage(slot.ref));
            assertTrue(memory.reservedBytes() <= before - REGISTRY_BYTES);
            assertThrows(IllegalStateException.class, old::size);
            slot.store = null;
            slot.state = PartitionState.REGISTERED;
            return true;
        }

        private boolean unregister(Slot slot) {
            if (slot.ref == null) {
                return false;
            }
            if (slot.store != null) {
                assertThrows(IllegalStateException.class, () -> registry.unregister(slot.ref));
                return false;
            }
            assertTrue(registry.unregister(slot.ref));
            stalePartitions.add(slot.ref);
            slot.ref = null;
            slot.state = null;
            return true;
        }

        private boolean create(Slot slot) {
            if (slot.store == null) {
                return false;
            }
            if (slot.state == PartitionState.DRAINING) {
                assertThrows(IllegalStateException.class, () -> slot.store.tryCreateLocal(layout, CHUNK_CAPACITY));
                return false;
            }
            long handle = slot.store.tryCreateLocal(layout, CHUNK_CAPACITY)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            if (slot.citizens.size() == ENTITY_CAPACITY) {
                assertEquals(GenerationalSlots.NO_HANDLE, handle);
                return false;
            }
            assertNotEquals(GenerationalSlots.NO_HANDLE, handle);
            var ref = slot.store.referenceLocal(handle).unwrapOrElse(() -> { throw new AssertionError(); });
            int value = random.nextInt();
            slot.store.setInt(handle, 0, 0, value);
            slot.citizens.add(new Citizen(ref, value));
            return true;
        }

        private boolean destroy(Slot slot) {
            if (slot.citizens.isEmpty()) {
                return false;
            }
            var citizen = slot.citizens.remove(random.nextInt(slot.citizens.size()));
            assertTrue(slot.store.destroyLocal(citizen.ref().handle()));
            assertFalse(slot.store.destroyLocal(citizen.ref().handle()));
            staleEntities.add(citizen.ref());
            return true;
        }

        private boolean migrationAttempt(Slot source) {
            // Keep unconstrained attempts for rejection coverage, but sometimes
            // select from eligible pairs so sparse active stores exercise migration.
            if (random.nextBoolean()) {
                return migrate(source, slots[random.nextInt(slots.length)]);
            }
            var candidates = new ArrayList<Slot>();
            for (var candidate : slots) {
                if (!candidate.citizens.isEmpty()) {
                    candidates.add(candidate);
                }
            }
            if (candidates.isEmpty()) {
                return false;
            }
            var from = candidates.get(random.nextInt(candidates.size()));
            var destinations = new ArrayList<Slot>();
            for (var candidate : slots) {
                if (candidate != from && candidate.state == PartitionState.ACTIVE
                        && candidate.citizens.size() < ENTITY_CAPACITY) {
                    destinations.add(candidate);
                }
            }
            return !destinations.isEmpty()
                    && migrate(from, destinations.get(random.nextInt(destinations.size())));
        }

        private boolean migrate(Slot source, Slot target) {
            if (source.citizens.isEmpty() || target.ref == null) {
                return false;
            }
            int index = random.nextInt(source.citizens.size());
            var citizen = source.citizens.get(index);
            var result = registry.migrate(citizen.ref(), target.ref, CHUNK_CAPACITY);
            if (source == target) {
                assertEquals(err(PartitionMigrationError.SAME_PARTITION), result);
            } else if (target.store == null) {
                assertEquals(err(PartitionMigrationError.DESTINATION_NOT_FOUND), result);
            } else if (target.state == PartitionState.DRAINING) {
                assertEquals(err(PartitionMigrationError.DESTINATION_DRAINING), result);
            } else if (target.citizens.size() == ENTITY_CAPACITY) {
                assertEquals(err(PartitionMigrationError.DESTINATION_FULL), result);
            } else {
                var moved = result.unwrapOrElse(error -> { throw new AssertionError(error); });
                source.citizens.remove(index);
                staleEntities.add(citizen.ref());
                target.citizens.add(new Citizen(moved, citizen.value()));
                return true;
            }
            return false;
        }

        private boolean write(Slot slot) {
            if (slot.state != PartitionState.ACTIVE || slot.citizens.isEmpty()) {
                return false;
            }
            int index = random.nextInt(slot.citizens.size());
            var citizen = slot.citizens.get(index);
            int next = random.nextInt();
            slot.store.setInt(citizen.ref().handle(), 0, 0, next);
            slot.citizens.set(index, new Citizen(citizen.ref(), next));
            return true;
        }

        private void verify() {
            var expected = new ArrayList<PartitionRef>();
            int attached = 0;
            for (var slot : slots) {
                if (slot.ref == null) {
                    assertTrue(registry.find(slot.name).isNone());
                    continue;
                }
                expected.add(slot.ref);
                assertEquals(some(slot.ref), registry.find(slot.name));
                assertEquals(some(slot.state), registry.state(slot.ref));
                if (slot.store == null) {
                    assertTrue(registry.storage(slot.ref).isNone());
                    assertTrue(slot.citizens.isEmpty());
                    continue;
                }
                attached++;
                assertEquals(some(slot.store), registry.storage(slot.ref));
                assertEquals(slot.citizens.size(), slot.store.size());
                for (var citizen : slot.citizens) {
                    assertEquals(some(slot.ref), registry.route(citizen.ref()));
                    assertTrue(slot.store.isLive(citizen.ref()));
                    assertEquals(citizen.value(), slot.store.getInt(citizen.ref().handle(), 0, 0));
                }
            }
            assertEquals(expected, registry.snapshot());
            assertEquals(expected.size(), registry.size());
            for (var ref : stalePartitions) {
                assertFalse(registry.isLive(ref));
                assertTrue(registry.storage(ref).isNone());
                assertTrue(registry.state(ref).isNone());
            }
            for (var ref : staleEntities) {
                assertTrue(registry.route(ref).isNone());
            }
            long reserved = memory.reservedBytes();
            assertTrue(reserved >= DIRECTORY_BYTES + (long) attached * REGISTRY_BYTES);
            assertTrue(reserved <= DIRECTORY_BYTES + (long) attached * STORE_LIMIT);
            assertEquals(0, registry.backgroundActiveCount());
        }

        @Override
        public void close() {
            for (var slot : slots) {
                if (slot.store != null) {
                    for (var citizen : slot.citizens) {
                        assertTrue(slot.store.destroyLocal(citizen.ref().handle()));
                    }
                    assertTrue(registry.beginDrain(slot.ref));
                    assertTrue(registry.pollDrain(slot.ref));
                    assertTrue(registry.closeStorage(slot.ref));
                }
                if (slot.ref != null) {
                    assertTrue(registry.unregister(slot.ref));
                }
            }
            assertEquals(0, registry.size());
            assertEquals(DIRECTORY_BYTES, memory.reservedBytes());
            scope.close();
            assertEquals(0, memory.reservedBytes());
        }
    }
}
