package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRegistrationError;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenPartitionPoolTest {
    private static final UUID HOME = new UUID(1, 2);
    private static final UUID FIRST = new UUID(3, 4);
    private static final UUID SECOND = new UUID(5, 6);
    private static final UUID THIRD = new UUID(7, 8);
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(CitizenPopulation.SCHEMA);
        return builder.build(Revision.INITIAL);
    }

    private static SettlementRegistry settlements(MemoryBudget budget) {
        var registry = SettlementRegistry.create(Map.of(WORLD,
                new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))), 1, budget)
                .ok().toOptional().orElseThrow();
        registry.found(HOME, FIRST, WORLD, new BlockPoint(0, 64, 0)).ok().toOptional().orElseThrow();
        return registry;
    }

    @Test
    void createsOnDemandAndReclaimsOnlyEmptyPartitions() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(65536);
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(256).ok().toOptional().orElseThrow(), 2)
                        .ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var configuration = new CitizenPartitionPool.Configuration(1, 2, 256, 4096);
                var pool = new CitizenPartitionPool(registry, budget, backend, catalog(), configuration);
                assertEquals(0, pool.partitionCount());
                assertTrue(pool.admit(settlements, FIRST, THIRD).isErr());
                assertEquals(0, registry.size());
                var a = pool.admit(settlements, FIRST, HOME).ok().toOptional().orElseThrow();
                var partitionA = registry.route(a).toOptional().orElseThrow();
                assertEquals(1, pool.partitionCount());
                assertTrue(pool.admit(settlements, FIRST, HOME).isErr());
                assertEquals(1, registry.size());
                var b = pool.admit(settlements, SECOND, HOME).ok().toOptional().orElseThrow();
                var partitionB = registry.route(b).toOptional().orElseThrow();
                assertNotEquals(partitionA, partitionB);
                assertEquals(2, pool.partitionCount());
                assertEquals(new CitizenPartitionPool.RegistrationRejected(PartitionRegistrationError.CAPACITY_EXHAUSTED),
                        pool.admit(settlements, THIRD, HOME).err().toOptional().orElseThrow());
                assertEquals(0, pool.reclaimEmpty(2));
                assertFalse(pool.remove(FIRST, b));
                assertTrue(pool.remove(FIRST, a));
                assertFalse(pool.remove(FIRST, a));
                assertEquals(0, pool.reclaimEmpty(0));
                var moved = pool.migrate(SECOND, partitionA, 1).ok().toOptional().orElseThrow();
                assertEquals(moved, pool.referenceFor(SECOND).toOptional().orElseThrow());
                assertFalse(pool.remove(SECOND, b));
                long before = budget.reservedBytes();
                assertEquals(1, pool.reclaimEmpty(1));
                assertTrue(budget.reservedBytes() < before);
                assertFalse(registry.isLive(partitionB));
                var c = pool.admit(settlements, THIRD, HOME).ok().toOptional().orElseThrow();
                assertEquals(2, pool.partitionCount());
                assertTrue(pool.remove(SECOND, moved));
                assertTrue(pool.remove(THIRD, c));
                assertEquals(1, pool.reclaimEmpty(1));
                assertEquals(1, pool.reclaimEmpty(5));
                assertEquals(0, pool.partitionCount());
                assertEquals(0, registry.size());
                assertEquals(baseline, budget.reservedBytes());
                assertThrows(IllegalArgumentException.class, () -> pool.reclaimEmpty(-1));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void boundedBalanceMovesStableIdentityAndStopsAtEquilibrium() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(65536);
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(256).ok().toOptional().orElseThrow(), 2)
                        .ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var pool = new CitizenPartitionPool(registry, budget, backend, catalog(),
                        new CitizenPartitionPool.Configuration(4, 8, 512, 4096));
                assertThrows(IllegalArgumentException.class, () -> pool.rebalance(-1, 1));
                assertThrows(IllegalArgumentException.class, () -> pool.rebalance(1, 0));
                assertTrue(pool.rebalance(1, 1).moves().isEmpty());
                var ids = new UUID[]{FIRST, SECOND, THIRD, new UUID(9, 10), new UUID(11, 12)};
                for (var id : ids) assertTrue(pool.admit(settlements, id, HOME).isOk());
                var a = registry.route(pool.referenceFor(FIRST).toOptional().orElseThrow()).toOptional().orElseThrow();
                var b = registry.route(pool.referenceFor(ids[4]).toOptional().orElseThrow()).toOptional().orElseThrow();
                assertTrue(pool.remove(ids[4], pool.referenceFor(ids[4]).toOptional().orElseThrow()));
                assertTrue(pool.rebalance(0, 1).moves().isEmpty());
                var first = pool.rebalance(1, 1);
                assertTrue(first.refusal().isNone());
                assertEquals(1, first.moves().size());
                var move = first.moves().getFirst();
                assertEquals(FIRST, move.citizen());
                assertTrue(registry.route(move.previous()).isNone());
                assertEquals(b, registry.route(move.current()).toOptional().orElseThrow());
                assertEquals(move.current(), pool.referenceFor(FIRST).toOptional().orElseThrow());
                assertEquals(3, registry.storage(a).toOptional().orElseThrow().size());
                assertEquals(1, registry.storage(b).toOptional().orElseThrow().size());
                var second = pool.rebalance(5, 1);
                assertEquals(1, second.moves().size());
                assertEquals(SECOND, second.moves().getFirst().citizen());
                assertTrue(second.refusal().isNone());
                assertTrue(pool.rebalance(5, 1).moves().isEmpty());
                assertEquals(2, registry.storage(a).toOptional().orElseThrow().size());
                assertEquals(2, registry.storage(b).toOptional().orElseThrow().size());
                assertTrue(registry.beginDrain(b));
                assertTrue(pool.remove(FIRST, pool.referenceFor(FIRST).toOptional().orElseThrow()));
                assertTrue(pool.remove(SECOND, pool.referenceFor(SECOND).toOptional().orElseThrow()));
                assertTrue(pool.rebalance(5, 1).moves().isEmpty());
                assertTrue(pool.remove(THIRD, pool.referenceFor(THIRD).toOptional().orElseThrow()));
                assertTrue(pool.remove(ids[3], pool.referenceFor(ids[3]).toOptional().orElseThrow()));
                assertEquals(2, pool.reclaimEmpty(2));
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void evacuationResumesAfterCapacityRefusalAndReleasesDrainedStore() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(65536);
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(256).ok().toOptional().orElseThrow(), 2)
                        .ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var pool = new CitizenPartitionPool(registry, budget, backend, catalog(),
                        new CitizenPartitionPool.Configuration(2, 4, 512, 4096));
                var first = pool.admit(settlements, FIRST, HOME).ok().toOptional().orElseThrow();
                var second = pool.admit(settlements, SECOND, HOME).ok().toOptional().orElseThrow();
                var third = pool.admit(settlements, THIRD, HOME).ok().toOptional().orElseThrow();
                var a = registry.route(first).toOptional().orElseThrow();
                var b = registry.route(third).toOptional().orElseThrow();
                assertEquals(a, registry.route(second).toOptional().orElseThrow());
                assertTrue(pool.evacuate(a, 2, 1).isErrAnd(CitizenPartitionDirectory.Admission.NOT_DRAINING::equals));
                assertThrows(IllegalArgumentException.class, () -> pool.evacuate(a, -1, 1));
                assertThrows(IllegalArgumentException.class, () -> pool.evacuate(a, 1, 0));
                assertTrue(pool.beginDrain(a));
                assertTrue(pool.beginDrain(a));
                var zero = pool.evacuate(a, 0, 1).ok().toOptional().orElseThrow();
                assertEquals(2, zero.remaining());
                assertTrue(zero.moves().isEmpty());
                var partial = pool.evacuate(a, 2, 1).ok().toOptional().orElseThrow();
                assertEquals(1, partial.moves().size());
                assertEquals(FIRST, partial.moves().getFirst().citizen());
                assertEquals(1, partial.remaining());
                assertTrue(partial.refusal().isSomeAnd(CitizenPartitionDirectory.Admission.CAPACITY::equals));
                assertTrue(registry.route(first).isNone());
                assertEquals(second, pool.referenceFor(SECOND).toOptional().orElseThrow());
                assertEquals(0, pool.reclaimEmpty(2));
                assertTrue(pool.remove(THIRD, third));
                var finished = pool.evacuate(a, 1, 1).ok().toOptional().orElseThrow();
                assertEquals(1, finished.moves().size());
                assertEquals(0, finished.remaining());
                assertTrue(finished.refusal().isNone());
                assertEquals(b, registry.route(finished.moves().getFirst().current()).toOptional().orElseThrow());
                assertEquals(0, pool.evacuate(a, 5, 1).ok().toOptional().orElseThrow().remaining());
                assertEquals(1, pool.reclaimEmpty(1));
                assertFalse(pool.beginDrain(a));
                assertTrue(pool.evacuate(a, 1, 1).isErrAnd(CitizenPartitionDirectory.Admission.PARTITION_NOT_ATTACHED::equals));
                assertTrue(pool.remove(FIRST, pool.referenceFor(FIRST).toOptional().orElseThrow()));
                assertTrue(pool.remove(SECOND, pool.referenceFor(SECOND).toOptional().orElseThrow()));
                assertEquals(1, pool.reclaimEmpty(1));
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void localMemoryExhaustionProvisionsAnotherPartitionBeforeLogicalCapacity() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(512).ok().toOptional().orElseThrow(), 2)
                        .ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var catalog = catalog();
                int indexBytes = CitizenIdentityIndex.memoryBytes(128);
                var probe = new CitizenPartitionPool(registry, budget, backend, catalog,
                        new CitizenPartitionPool.Configuration(64, 128, 4096, 65536));
                for (int i = 0; i < 32; i++) {
                    var id = new UUID(100, i);
                    assertTrue(probe.admit(settlements, id, HOME).isOk());
                }
                assertEquals(1, probe.partitionCount());
                // Measure the exact registry and first archetype allocation, excluding
                // the separately budgeted UUID index. No hardcoded allocator overhead.
                long oneChunkBudget = budget.reservedBytes() - baseline - indexBytes;
                assertTrue(oneChunkBudget >= 4096);
                for (int i = 0; i < 32; i++) {
                    var id = new UUID(100, i);
                    assertTrue(probe.remove(id, probe.referenceFor(id).toOptional().orElseThrow()));
                }
                assertEquals(1, probe.reclaimEmpty(1));
                assertEquals(baseline, budget.reservedBytes());

                var pool = new CitizenPartitionPool(registry, budget, backend, catalog,
                        new CitizenPartitionPool.Configuration(64, 128, 4096, oneChunkBudget));
                var residents = new java.util.LinkedHashMap<UUID, io.github.f000nkkk.livingrealms.core.ecs.EntityRef>();
                for (int i = 0; i < 33; i++) {
                    var id = new UUID(101, i);
                    residents.put(id, pool.admit(settlements, id, HOME).ok().toOptional().orElseThrow());
                }
                assertEquals(2, pool.partitionCount());
                var first = registry.route(residents.get(new UUID(101, 0))).toOptional().orElseThrow();
                var second = registry.route(residents.get(new UUID(101, 32))).toOptional().orElseThrow();
                assertNotEquals(first, second);
                assertEquals(32, registry.storage(first).toOptional().orElseThrow().size());
                assertEquals(1, registry.storage(second).toOptional().orElseThrow().size());
                residents.forEach((id, ref) -> assertEquals(ref, pool.referenceFor(id).toOptional().orElseThrow()));
                residents.forEach((id, ref) -> assertTrue(pool.remove(id, ref)));
                assertEquals(2, pool.reclaimEmpty(2));
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void seededLifecycleMatchesIndependentIdentityModelOnBothBackends() {
        exerciseSeededLifecycle(false);
        exerciseSeededLifecycle(true);
    }

    private static void exerciseSeededLifecycle(boolean indexed) {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(1024).ok().toOptional().orElseThrow(), 6)
                        .ok().toOptional().orElseThrow();
                var routes = indexed ? CitizenIdentityIndex.allocate(scope.allocateArena(CitizenIdentityIndex.memoryBytes(128))
                        .ok().toOptional().orElseThrow(), 128).ok().toOptional().orElseThrow() : null;
                long baseline = budget.reservedBytes();
                var configuration = new CitizenPartitionPool.Configuration(8, 16, 1024, 8192);
                var pool = indexed ? new CitizenPartitionPool(registry, budget, backend, catalog(), configuration, routes)
                        : new CitizenPartitionPool(registry, budget, backend, catalog(), configuration);
                var expected = new java.util.HashMap<UUID, io.github.f000nkkk.livingrealms.core.ecs.EntityRef>();
                var random = new java.util.Random(0x51A7EL);
                var keys = new UUID[64];
                for (int i = 0; i < keys.length; i++) keys[i] = new UUID(123, i);
                int admissions = 0;
                int removals = 0;
                int moves = 0;
                for (int step = 0; step < 1200; step++) {
                    var id = keys[random.nextInt(keys.length)];
                    var prior = expected.get(id);
                    switch (random.nextInt(8)) {
                        case 0, 1, 2 -> {
                            var result = pool.admit(settlements, id, HOME);
                            if (prior != null) {
                                assertTrue(result.isErr());
                            } else if (result.isOk()) {
                                expected.put(id, result.ok().toOptional().orElseThrow());
                                admissions++;
                            } else {
                                assertEquals(48, expected.size());
                            }
                        }
                        case 3, 4 -> {
                            if (prior != null) {
                                assertTrue(pool.remove(id, prior));
                                assertFalse(pool.remove(id, prior));
                                assertTrue(registry.route(prior).isNone());
                                expected.remove(id);
                                removals++;
                            } else {
                                assertTrue(pool.referenceFor(id).isNone());
                            }
                        }
                        case 5 -> {
                            var partitions = registry.snapshot();
                            if (prior != null && !partitions.isEmpty()) {
                                var target = partitions.get(random.nextInt(partitions.size()));
                                var result = pool.migrate(id, target, 8);
                                if (result.isOk()) {
                                    var current = result.ok().toOptional().orElseThrow();
                                    assertEquals(target, registry.route(current).toOptional().orElseThrow());
                                    assertTrue(registry.route(prior).isNone());
                                    expected.put(id, current);
                                    moves++;
                                } else {
                                    assertEquals(prior, pool.referenceFor(id).toOptional().orElseThrow());
                                }
                            }
                        }
                        case 6 -> {
                            var report = pool.rebalance(3, 8);
                            assertTrue(report.moves().size() <= 3);
                            assertTrue(report.refusal().isNone());
                            for (var move : report.moves()) {
                                assertEquals(expected.get(move.citizen()), move.previous());
                                assertTrue(registry.route(move.previous()).isNone());
                                expected.put(move.citizen(), move.current());
                                moves++;
                            }
                        }
                        default -> assertTrue(pool.reclaimEmpty(2) <= 2);
                    }
                    int live = registry.snapshot().stream()
                            .mapToInt(partition -> registry.storage(partition).toOptional().orElseThrow().size()).sum();
                    assertEquals(expected.size(), live, "live rows at step " + step);
                    if (indexed) assertEquals(expected.size(), routes.size());
                    assertEquals(registry.size(), pool.partitionCount());
                    for (var key : keys) {
                        var actual = pool.referenceFor(key).toOptional().orElse(null);
                        assertEquals(expected.get(key), actual, "UUID " + key + " at step " + step);
                        if (actual != null) {
                            assertTrue(registry.route(actual).isSome());
                            if (indexed) assertEquals(registry.route(actual).toOptional().orElseThrow().handle(), routes.handle(key));
                        } else if (indexed) {
                            assertEquals(io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots.NO_HANDLE, routes.handle(key));
                        }
                    }
                    assertTrue(budget.reservedBytes() >= baseline);
                }
                assertTrue(admissions > 100);
                assertTrue(removals > 100);
                assertTrue(moves > 0);
                expected.forEach((id, ref) -> assertTrue(pool.remove(id, ref)));
                assertEquals(pool.partitionCount(), pool.reclaimEmpty(6));
                assertEquals(0, registry.size());
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void explicitProvisionAndTargetedAdmissionNeverFallback() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(65536);
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(256).ok().toOptional().orElseThrow(), 2)
                        .ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var pool = new CitizenPartitionPool(registry, budget, backend, catalog(),
                        new CitizenPartitionPool.Configuration(1, 2, 256, 4096));
                var a = pool.provision().ok().toOptional().orElseThrow();
                var b = pool.provision().ok().toOptional().orElseThrow();
                assertEquals(2, pool.partitionCount());
                assertEquals(0, registry.storage(a).toOptional().orElseThrow().size());
                assertEquals(0, registry.storage(b).toOptional().orElseThrow().size());
                assertEquals(new CitizenPartitionPool.RegistrationRejected(PartitionRegistrationError.CAPACITY_EXHAUSTED),
                        pool.provision().err().toOptional().orElseThrow());
                long emptyBytes = budget.reservedBytes();
                assertEquals(new CitizenPartitionPool.DirectoryRejected(new CitizenPartitionDirectory.PopulationRejected(
                        CitizenPopulation.Admission.UNKNOWN_SETTLEMENT)),
                        pool.admitTo(b, settlements, FIRST, THIRD).err().toOptional().orElseThrow());
                assertEquals(emptyBytes, budget.reservedBytes());
                var first = pool.admitTo(b, settlements, FIRST, HOME).ok().toOptional().orElseThrow();
                assertEquals(b, registry.route(first).toOptional().orElseThrow());
                assertEquals(new CitizenPartitionPool.DirectoryRejected(CitizenPartitionDirectory.Admission.DUPLICATE),
                        pool.admitTo(a, settlements, FIRST, HOME).err().toOptional().orElseThrow());
                assertEquals(new CitizenPartitionPool.DirectoryRejected(CitizenPartitionDirectory.Admission.CAPACITY),
                        pool.admitTo(b, settlements, SECOND, HOME).err().toOptional().orElseThrow());
                assertEquals(0, registry.storage(a).toOptional().orElseThrow().size());
                assertTrue(pool.beginDrain(a));
                assertEquals(new CitizenPartitionPool.DirectoryRejected(CitizenPartitionDirectory.Admission.DRAINING),
                        pool.admitTo(a, settlements, SECOND, HOME).err().toOptional().orElseThrow());
                assertEquals(1, pool.reclaimEmpty(1));
                assertEquals(new CitizenPartitionPool.DirectoryRejected(CitizenPartitionDirectory.Admission.PARTITION_NOT_ATTACHED),
                        pool.admitTo(a, settlements, SECOND, HOME).err().toOptional().orElseThrow());
                var replacement = pool.provision().ok().toOptional().orElseThrow();
                assertNotEquals(a, replacement);
                var second = pool.admitTo(replacement, settlements, SECOND, HOME).ok().toOptional().orElseThrow();
                assertEquals(replacement, registry.route(second).toOptional().orElseThrow());
                assertTrue(pool.remove(FIRST, first));
                assertTrue(pool.remove(SECOND, second));
                assertEquals(2, pool.reclaimEmpty(2));
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void explicitEmptyProvisionRollsBackOnMemoryRefusal() {
        for (var backend : MemoryBackend.values()) {
            var root = new MemoryBudget(65536);
            try (var scope = new MemoryScope(root, backend)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(256).ok().toOptional().orElseThrow(), 1)
                        .ok().toOptional().orElseThrow();
                long baseline = root.reservedBytes();
                for (long bytes : new long[]{0, 256}) {
                    var budget = root.child(bytes);
                    var pool = new CitizenPartitionPool(registry, budget, backend, catalog(),
                            new CitizenPartitionPool.Configuration(1, 2, 256, 4096));
                    assertInstanceOf(CitizenPartitionPool.MemoryRejected.class,
                            pool.provision().err().toOptional().orElseThrow());
                    assertEquals(0, pool.partitionCount());
                    assertEquals(0, registry.size());
                    assertEquals(0, budget.reservedBytes());
                    assertEquals(baseline, root.reservedBytes());
                }
            }
            assertEquals(0, root.reservedBytes());
        }
    }

    @Test
    void failedProvisioningReleasesRegistrationStoreAndIndex() {
        for (var backend : MemoryBackend.values()) {
            var root = new MemoryBudget(65536);
            try (var scope = new MemoryScope(root, backend); var settlements = settlements(root)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(256).ok().toOptional().orElseThrow(), 1)
                        .ok().toOptional().orElseThrow();
                long baseline = root.reservedBytes();
                for (long bytes : new long[]{0, 256, 304, 4096}) {
                    var budget = root.child(bytes);
                    long partitionBytes = bytes == 4096 ? 256 : 4096;
                    var pool = new CitizenPartitionPool(registry, budget, backend, catalog(),
                            new CitizenPartitionPool.Configuration(1, 2, 256, partitionBytes));
                    assertTrue(pool.admit(settlements, FIRST, HOME).isErr());
                    assertEquals(0, pool.partitionCount());
                    assertEquals(0, registry.size());
                    assertEquals(0, budget.reservedBytes());
                    assertEquals(baseline, root.reservedBytes());
                    assertTrue(pool.referenceFor(FIRST).isNone());
                }
            }
            assertEquals(0, root.reservedBytes());
        }
    }

    @Test
    void rejectsForeignRegistryMembershipAndDoesNotProvisionForInvalidIdentity() {
        var budget = new MemoryBudget(65536);
        try (var scope = new MemoryScope(budget, MemoryBackend.HEAP); var settlements = settlements(budget)) {
            var registry = PartitionRegistry.allocate(scope.allocateArena(256).ok().toOptional().orElseThrow(), 2)
                    .ok().toOptional().orElseThrow();
            var config = new CitizenPartitionPool.Configuration(1, 2, 256, 4096);
            var foreign = registry.register(new NamespacedId("livingrealms", "foreign")).ok().toOptional().orElseThrow();
            assertThrows(IllegalArgumentException.class,
                    () -> new CitizenPartitionPool(registry, budget, MemoryBackend.HEAP, catalog(), config));
            assertTrue(registry.unregister(foreign));
            var pool = new CitizenPartitionPool(registry, budget, MemoryBackend.HEAP, catalog(), config);
            var injected = registry.register(new NamespacedId("livingrealms", "outside")).ok().toOptional().orElseThrow();
            assertFalse(pool.beginDrain(injected));
            assertThrows(IllegalStateException.class, () -> pool.reclaimEmpty(1));
            assertTrue(registry.unregister(injected));
            long before = budget.reservedBytes();
            assertTrue(pool.admit(settlements, FIRST, THIRD).isErr());
            assertEquals(0, pool.partitionCount());
            assertEquals(before, budget.reservedBytes());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void validatesConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> new CitizenPartitionPool.Configuration(0, 2, 256, 4096));
        assertThrows(IllegalArgumentException.class, () -> new CitizenPartitionPool.Configuration(257, 1024, 256, 4096));
        assertThrows(IllegalArgumentException.class, () -> new CitizenPartitionPool.Configuration(2, 2, 256, 4096));
        assertThrows(IllegalArgumentException.class, () -> new CitizenPartitionPool.Configuration(1, 2, 0, 4096));
        assertThrows(IllegalArgumentException.class, () -> new CitizenPartitionPool.Configuration(1, 2, 256, 255));
    }
}
