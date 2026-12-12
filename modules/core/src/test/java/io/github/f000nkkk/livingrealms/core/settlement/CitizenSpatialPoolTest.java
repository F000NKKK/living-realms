package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EntityRef;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.*;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenSpatialPoolTest {
    private static final UUID HOME = new UUID(1, 2);
    private static final UUID FIRST = new UUID(3, 4);
    private static final UUID SECOND = new UUID(5, 6);
    private static final UUID THIRD = new UUID(7, 8);
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        for (var schema : List.of(CitizenPopulation.SCHEMA, CitizenPosition.SCHEMA)) {
            builder.register(schema).ok().toOptional().orElseThrow();
        }
        return builder.build(Revision.INITIAL);
    }

    private static SettlementRegistry settlements(MemoryBudget budget) {
        var registry = SettlementRegistry.create(Map.of(WORLD,
                new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))), 1, budget)
                .ok().toOptional().orElseThrow();
        registry.found(HOME, FIRST, WORLD, new BlockPoint(0, 64, 0)).ok().toOptional().orElseThrow();
        return registry;
    }

    private static CitizenPosition positions(PartitionRegistry registry, ComponentTypeRegistry catalog, EntityRef ref) {
        return new CitizenPosition(registry.storage(registry.route(ref).toOptional().orElseThrow())
                .toOptional().orElseThrow(), catalog);
    }

    @Test
    void synchronizesActualPositionAcrossZeroAndRetainsIdentityOnCapacityRefusal() throws java.io.IOException {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(65536);
            var catalog = catalog();
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(512).ok().toOptional().orElseThrow(), 2)
                        .ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var configuration = new CitizenPartitionPool.Configuration(2, 4, 512, 8192);
                assertThrows(IllegalArgumentException.class, () ->
                        new CitizenSpatialPool(registry, budget, backend, catalog, configuration, 0));
                var pool = new CitizenSpatialPool(registry, budget, backend, catalog, configuration, 16);
                assertTrue(pool.admit(settlements, FIRST, THIRD).isErr());
                assertTrue(pool.synchronize(settlements, FIRST, 1).isErrAnd(CitizenSpatialPool.Admission.UNKNOWN_CITIZEN::equals));
                assertThrows(IllegalArgumentException.class, () -> pool.synchronize(settlements, FIRST, 0));
                assertThrows(IllegalArgumentException.class, () -> pool.reclaimEmpty(-1));
                var first = pool.admit(settlements, FIRST, HOME).ok().toOptional().orElseThrow();
                var second = pool.admit(settlements, SECOND, HOME).ok().toOptional().orElseThrow();
                var waiting = registry.route(first).toOptional().orElseThrow();
                assertEquals(waiting, registry.route(second).toOptional().orElseThrow());
                assertTrue(pool.locality(waiting).toOptional().orElseThrow().isNone());
                assertTrue(pool.admit(settlements, FIRST, HOME).isErrAnd(CitizenSpatialPool.Admission.DUPLICATE::equals));
                assertEquals(first, pool.synchronize(settlements, FIRST, 1).ok().toOptional().orElseThrow());
                var left = new BlockPoint(-1, 64, 0);
                var right = new BlockPoint(0, 64, 0);
                assertTrue(positions(registry, catalog, first).place(settlements, first, WORLD, left).isOk());
                var moved = pool.synchronize(settlements, FIRST, 1).ok().toOptional().orElseThrow();
                var region = registry.route(moved).toOptional().orElseThrow();
                assertEquals(some(new CitizenRegion(WORLD, 16, -1, 0)), pool.locality(region).toOptional().orElseThrow());
                assertTrue(registry.route(first).isNone());
                assertEquals(left, positions(registry, catalog, moved).position(moved).toOptional().orElseThrow());
                assertEquals(moved, pool.synchronize(settlements, FIRST, 1).ok().toOptional().orElseThrow());
                assertTrue(positions(registry, catalog, moved).place(settlements, moved, WORLD, right).isOk());
                long before = budget.reservedBytes();
                assertTrue(pool.synchronize(settlements, FIRST, 1).isErr());
                assertEquals(before, budget.reservedBytes());
                assertEquals(moved, pool.referenceFor(FIRST).toOptional().orElseThrow());
                assertEquals(right, positions(registry, catalog, moved).position(moved).toOptional().orElseThrow());
                var captured = pool.snapshot();
                assertEquals(16, captured.blocksPerRegion());
                assertEquals(2, captured.partitions().size());
                assertEquals(2, captured.partitions().stream().mapToInt(p -> p.citizens().size()).sum());
                var pending = captured.partitions().stream().filter(p -> p.locality().isSome()).findFirst().orElseThrow();
                assertEquals(some(new CitizenRegion(WORLD, 16, -1, 0)), pending.locality());
                assertEquals(FIRST, pending.citizens().getFirst().identity().citizen());
                assertEquals(right, pending.citizens().getFirst().position().toOptional().orElseThrow());
                assertEquals(0, pool.reclaimEmpty(2));
                assertTrue(pool.remove(SECOND, second));
                assertEquals(0, pool.reclaimEmpty(0));
                assertEquals(1, pool.reclaimEmpty(1));
                assertTrue(pool.locality(waiting).isNone());
                var crossed = pool.synchronize(settlements, FIRST, 1).ok().toOptional().orElseThrow();
                var east = registry.route(crossed).toOptional().orElseThrow();
                assertEquals(some(new CitizenRegion(WORLD, 16, 0, 0)), pool.locality(east).toOptional().orElseThrow());
                assertTrue(registry.route(moved).isNone());
                assertEquals(1, pool.reclaimEmpty(2));
                assertTrue(pool.locality(region).isNone());
                assertTrue(positions(registry, catalog, crossed).unplace(crossed).isOk());
                var unplaced = pool.synchronize(settlements, FIRST, 1).ok().toOptional().orElseThrow();
                assertTrue(pool.locality(registry.route(unplaced).toOptional().orElseThrow()).toOptional().orElseThrow().isNone());
                assertTrue(positions(registry, catalog, unplaced).position(unplaced).isNone());
                assertFalse(pool.remove(FIRST, crossed));
                assertTrue(pool.remove(FIRST, unplaced));
                assertEquals(2, pool.reclaimEmpty(2));
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void overflowNeverBorrowsAnotherLocality() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(65536);
            var catalog = catalog();
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(512).ok().toOptional().orElseThrow(), 4)
                        .ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var pool = new CitizenSpatialPool(registry, budget, backend, catalog,
                        new CitizenPartitionPool.Configuration(2, 4, 512, 8192), 16);
                var a = pool.admit(settlements, FIRST, HOME).ok().toOptional().orElseThrow();
                var b = pool.admit(settlements, SECOND, HOME).ok().toOptional().orElseThrow();
                var c = pool.admit(settlements, THIRD, HOME).ok().toOptional().orElseThrow();
                var point = new BlockPoint(-1, 64, 0);
                assertTrue(positions(registry, catalog, a).place(settlements, a, WORLD, point).isOk());
                var first = pool.synchronize(settlements, FIRST, 2).ok().toOptional().orElseThrow();
                assertTrue(positions(registry, catalog, b).place(settlements, b, WORLD, point).isOk());
                var second = pool.synchronize(settlements, SECOND, 2).ok().toOptional().orElseThrow();
                var regionA = registry.route(first).toOptional().orElseThrow();
                var regionB = registry.route(second).toOptional().orElseThrow();
                assertEquals(regionA, regionB);
                assertTrue(positions(registry, catalog, c).place(settlements, c, WORLD, point).isOk());
                var third = pool.synchronize(settlements, THIRD, 2).ok().toOptional().orElseThrow();
                var regionC = registry.route(third).toOptional().orElseThrow();
                assertNotEquals(regionA, regionC);
                assertEquals(pool.locality(regionA), pool.locality(regionC));
                assertEquals(4, registry.size());
                assertEquals(2, pool.reclaimEmpty(4));
                assertTrue(pool.remove(FIRST, first));
                assertTrue(pool.remove(SECOND, second));
                assertTrue(pool.remove(THIRD, third));
                assertEquals(2, pool.reclaimEmpty(4));
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
