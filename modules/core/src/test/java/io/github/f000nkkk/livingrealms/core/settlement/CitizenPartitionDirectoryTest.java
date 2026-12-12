package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.ecs.*;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenPartitionDirectoryTest {
    private static final UUID HOME = new UUID(1, 2);
    private static final UUID CITIZEN = new UUID(3, 4);
    private static final UUID OTHER = new UUID(5, 6);
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final BlockPoint CENTER = new BlockPoint(0, 64, 0);

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        for (var schema : List.of(CitizenPopulation.SCHEMA, CitizenPosition.SCHEMA,
                CitizenLifeStorage.SCHEMA, CitizenGenomeStorage.SCHEMA, CitizenLineageStorage.SCHEMA)) {
            builder.register(schema).ok().toOptional().orElseThrow();
        }
        return builder.build(Revision.INITIAL);
    }

    private static PartitionRef partition(PartitionRegistry registry, String name) {
        return registry.register(new NamespacedId("livingrealms", name)).ok().toOptional().orElseThrow();
    }

    private static EcsStorage store(PartitionRegistry registry, PartitionRef partition, MemoryBudget budget,
            MemoryBackend backend, ComponentTypeRegistry catalog, int bytes) {
        return registry.openStorage(partition, budget, backend, 512, 8, catalog, bytes)
                .ok().toOptional().orElseThrow();
    }

    @Test
    void migrationPreservesProfileAndIdentityAcrossStoresAndRejectsWithoutLosingSource() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(65536);
            var catalog = catalog();
            try (var scope = new MemoryScope(budget, backend);
                    var settlements = SettlementRegistry.create(Map.of(WORLD,
                            new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))),
                            1, budget).ok().toOptional().orElseThrow()) {
                settlements.found(HOME, OTHER, WORLD, CENTER).ok().toOptional().orElseThrow();
                var registry = PartitionRegistry.allocate(scope.allocateArena(512).ok().toOptional().orElseThrow(), 4)
                        .ok().toOptional().orElseThrow();
                var a = partition(registry, "a");
                var b = partition(registry, "b");
                var limited = partition(registry, "limited");
                var missing = partition(registry, "missing");
                var source = store(registry, a, budget, backend, catalog, 8192);
                var target = store(registry, b, budget, backend, catalog, 8192);
                store(registry, limited, budget, backend, catalog, 512);
                var directory = new CitizenPartitionDirectory(registry);
                var arena = scope.allocateArena(1024).ok().toOptional().orElseThrow();
                assertTrue(directory.attach(missing, catalog, arena, 8).isErrAnd(CitizenPartitionDirectory.Admission.PARTITION_NOT_ATTACHED::equals));
                assertTrue(directory.admit(missing, settlements, CITIZEN, HOME)
                        .isErrAnd(CitizenPartitionDirectory.Admission.PARTITION_NOT_ATTACHED::equals));
                assertTrue(directory.rebalance(1, 1).moves().isEmpty());
                assertEquals(0, directory.attach(a, catalog, arena, 8).ok().toOptional().orElseThrow());
                assertTrue(directory.attach(a, catalog, arena, 8).isErrAnd(CitizenPartitionDirectory.Admission.ALREADY_ATTACHED::equals));
                assertEquals(0, directory.attach(b, catalog, arena, 2).ok().toOptional().orElseThrow());
                assertEquals(0, directory.attach(limited, catalog, arena, 8).ok().toOptional().orElseThrow());
                var ref = directory.admit(a, settlements, CITIZEN, HOME).ok().toOptional().orElseThrow();
                assertEquals(ref, directory.referenceFor(CITIZEN).toOptional().orElseThrow());
                assertTrue(directory.admit(b, settlements, CITIZEN, HOME).isErrAnd(CitizenPartitionDirectory.Admission.DUPLICATE::equals));
                var genome = CitizenGenetics.founder(42, CITIZEN);
                var life = new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, -8000);
                var lineage = new CitizenLineage.Parents(new UUID(8, 9), new UUID(10, 11));
                assertTrue(new CitizenGenomeStorage(source, catalog).initialize(ref, genome).isOk());
                assertTrue(new CitizenLifeStorage(source, catalog).initialize(ref, life).isOk());
                assertTrue(new CitizenLineageStorage(source, catalog).initialize(ref, lineage).isOk());
                assertTrue(new CitizenPosition(source, catalog).place(settlements, ref, WORLD, CENTER).isOk());
                assertFalse(directory.detach(a));
                assertTrue(directory.migrate(OTHER, b, 2).isErrAnd(CitizenPartitionDirectory.Admission.UNKNOWN_CITIZEN::equals));
                assertTrue(directory.migrate(CITIZEN, missing, 2).isErrAnd(CitizenPartitionDirectory.Admission.PARTITION_NOT_ATTACHED::equals));
                assertThrows(IllegalArgumentException.class, () -> directory.migrate(CITIZEN, b, 0));
                assertEquals(new CitizenPartitionDirectory.MigrationRejected(PartitionMigrationError.SAME_PARTITION),
                        directory.migrate(CITIZEN, a, 2).err().toOptional().orElseThrow());
                assertEquals(new CitizenPartitionDirectory.MigrationRejected(PartitionMigrationError.DESTINATION_ALLOCATION_REJECTED),
                        directory.migrate(CITIZEN, limited, 2).err().toOptional().orElseThrow());
                assertEquals(ref, directory.referenceFor(CITIZEN).toOptional().orElseThrow());
                assertTrue(source.isLive(ref));
                var occupied = directory.admit(b, settlements, OTHER, HOME).ok().toOptional().orElseThrow();
                assertTrue(directory.admit(b, settlements, new UUID(7, 7), HOME).isErrAnd(CitizenPartitionDirectory.Admission.CAPACITY::equals));
                assertTrue(directory.migrate(CITIZEN, b, 2).isErrAnd(CitizenPartitionDirectory.Admission.CAPACITY::equals));
                assertTrue(directory.rebalance(1, 2).moves().isEmpty());
                var otherMoved = directory.migrate(OTHER, a, 2).ok().toOptional().orElseThrow();
                assertFalse(target.isLive(occupied));
                var moved = directory.migrate(CITIZEN, b, 2).ok().toOptional().orElseThrow();
                assertFalse(source.isLive(ref));
                assertEquals(moved, directory.referenceFor(CITIZEN).toOptional().orElseThrow());
                assertEquals(b, registry.route(moved).toOptional().orElseThrow());
                assertEquals(new CitizenPopulation.Identity(CITIZEN, HOME),
                        new CitizenPopulation(target, catalog).identity(moved).toOptional().orElseThrow());
                assertEquals(genome, new CitizenGenomeStorage(target, catalog).genome(moved).toOptional().orElseThrow());
                assertEquals(life, new CitizenLifeStorage(target, catalog).profile(moved).toOptional().orElseThrow());
                assertEquals(lineage, new CitizenLineageStorage(target, catalog).lineage(moved).toOptional().orElseThrow());
                assertEquals(CENTER, new CitizenPosition(target, catalog).position(moved).toOptional().orElseThrow());
                assertTrue(registry.beginDrain(b));
                assertTrue(directory.admit(b, settlements, new UUID(9, 9), HOME).isErrAnd(CitizenPartitionDirectory.Admission.DRAINING::equals));
                var back = directory.migrate(CITIZEN, a, 2).ok().toOptional().orElseThrow();
                assertEquals(back, directory.referenceFor(CITIZEN).toOptional().orElseThrow());
                assertFalse(target.isLive(moved));
                assertTrue(directory.detach(b));
                assertFalse(directory.detach(b));
                assertTrue(registry.closeStorage(b));
                assertTrue(directory.detach(limited));
                assertTrue(registry.closeStorage(limited));
                // Test fixture teardown only; live directory bindings must not be used afterwards.
                assertTrue(source.destroyLocal(back.handle()));
                assertTrue(source.destroyLocal(otherMoved.handle()));
                assertTrue(registry.closeStorage(a));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void balancedAdmissionSkipsUnavailablePartitionsAndRetriesResourceRefusal() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(65536);
            var catalog = catalog();
            try (var scope = new MemoryScope(budget, backend);
                    var settlements = SettlementRegistry.create(Map.of(WORLD,
                            new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))),
                            1, budget).ok().toOptional().orElseThrow()) {
                settlements.found(HOME, OTHER, WORLD, CENTER).ok().toOptional().orElseThrow();
                var registry = PartitionRegistry.allocate(scope.allocateArena(512).ok().toOptional().orElseThrow(), 4)
                        .ok().toOptional().orElseThrow();
                var limited = partition(registry, "a_limited");
                var a = partition(registry, "b");
                var b = partition(registry, "c");
                partition(registry, "d_unattached");
                store(registry, limited, budget, backend, catalog, 512);
                var first = store(registry, a, budget, backend, catalog, 8192);
                var second = store(registry, b, budget, backend, catalog, 8192);
                var directory = new CitizenPartitionDirectory(registry);
                assertTrue(directory.admitBalanced(settlements, CITIZEN, HOME)
                        .isErrAnd(CitizenPartitionDirectory.Admission.CAPACITY::equals));
                var arena = scope.allocateArena(512).ok().toOptional().orElseThrow();
                assertTrue(directory.attach(limited, catalog, arena, 2).isOk());
                assertTrue(directory.admitBalanced(settlements, CITIZEN, HOME)
                        .isErrAnd(e -> e instanceof CitizenPartitionDirectory.PopulationRejected rejected
                                && rejected.cause() instanceof CitizenPopulation.AllocationRejected));
                assertTrue(directory.referenceFor(CITIZEN).isNone());
                assertTrue(directory.attach(a, catalog, arena, 2).isOk());
                assertTrue(directory.attach(b, catalog, arena, 4).isOk());
                assertTrue(directory.admitBalanced(settlements, CITIZEN, new UUID(99, 99))
                        .isErrAnd(e -> e.equals(new CitizenPartitionDirectory.PopulationRejected(
                                CitizenPopulation.Admission.UNKNOWN_SETTLEMENT))));
                var one = directory.admitBalanced(settlements, CITIZEN, HOME).ok().toOptional().orElseThrow();
                assertEquals(a, registry.route(one).toOptional().orElseThrow());
                assertTrue(directory.admitBalanced(settlements, CITIZEN, HOME)
                        .isErrAnd(CitizenPartitionDirectory.Admission.DUPLICATE::equals));
                var two = directory.admitBalanced(settlements, OTHER, HOME).ok().toOptional().orElseThrow();
                assertEquals(b, registry.route(two).toOptional().orElseThrow());
                assertTrue(registry.beginDrain(a));
                var threeId = new UUID(8, 8);
                var three = directory.admitBalanced(settlements, threeId, HOME).ok().toOptional().orElseThrow();
                assertEquals(b, registry.route(three).toOptional().orElseThrow());
                assertTrue(registry.beginDrain(limited));
                assertTrue(directory.admitBalanced(settlements, new UUID(9, 9), HOME)
                        .isErrAnd(CitizenPartitionDirectory.Admission.CAPACITY::equals));
                assertEquals(1, first.size());
                assertEquals(2, second.size());
                assertEquals(three, directory.referenceFor(threeId).toOptional().orElseThrow());
                assertTrue(first.destroyLocal(one.handle()));
                assertTrue(second.destroyLocal(two.handle()));
                assertTrue(second.destroyLocal(three.handle()));
                assertTrue(registry.closeStorage(a));
                assertTrue(registry.closeStorage(b));
                assertTrue(registry.closeStorage(limited));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void balanceRefusalLeavesSourceAndIndexIntact() {
        var budget = new MemoryBudget(65536);
        var catalog = catalog();
        try (var scope = new MemoryScope(budget, MemoryBackend.HEAP);
                var settlements = SettlementRegistry.create(Map.of(WORLD,
                        new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))),
                        1, budget).ok().toOptional().orElseThrow()) {
            settlements.found(HOME, OTHER, WORLD, CENTER).ok().toOptional().orElseThrow();
            var registry = PartitionRegistry.allocate(scope.allocateArena(256).ok().toOptional().orElseThrow(), 2)
                    .ok().toOptional().orElseThrow();
            var a = partition(registry, "a");
            var b = partition(registry, "b");
            var source = store(registry, a, budget, MemoryBackend.HEAP, catalog, 8192);
            var target = store(registry, b, budget, MemoryBackend.HEAP, catalog, 512);
            var directory = new CitizenPartitionDirectory(registry);
            var arena = scope.allocateArena(512).ok().toOptional().orElseThrow();
            assertTrue(directory.attach(a, catalog, arena, 8).isOk());
            assertTrue(directory.attach(b, catalog, arena, 8).isOk());
            var first = directory.admit(a, settlements, CITIZEN, HOME).ok().toOptional().orElseThrow();
            var second = directory.admit(a, settlements, OTHER, HOME).ok().toOptional().orElseThrow();
            long before = budget.reservedBytes();
            var report = directory.rebalance(10, 2);
            assertTrue(report.moves().isEmpty());
            assertEquals(new CitizenPartitionDirectory.MigrationRejected(PartitionMigrationError.DESTINATION_ALLOCATION_REJECTED),
                    report.refusal().toOptional().orElseThrow());
            assertEquals(first, directory.referenceFor(CITIZEN).toOptional().orElseThrow());
            assertEquals(second, directory.referenceFor(OTHER).toOptional().orElseThrow());
            assertEquals(2, source.size());
            assertEquals(0, target.size());
            assertEquals(before, budget.reservedBytes());
            assertTrue(directory.remove(CITIZEN, first));
            assertTrue(directory.remove(OTHER, second));
            assertTrue(directory.detach(a));
            assertTrue(directory.detach(b));
            assertTrue(registry.closeStorage(a));
            assertTrue(registry.closeStorage(b));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void evacuationRetriesMemoryRejectedDestinationWithoutLosingCitizen() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(65536);
            var catalog = catalog();
            try (var scope = new MemoryScope(budget, backend);
                    var settlements = SettlementRegistry.create(Map.of(WORLD,
                            new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))),
                            1, budget).ok().toOptional().orElseThrow()) {
                settlements.found(HOME, OTHER, WORLD, CENTER).ok().toOptional().orElseThrow();
                var registry = PartitionRegistry.allocate(scope.allocateArena(512).ok().toOptional().orElseThrow(), 3)
                        .ok().toOptional().orElseThrow();
                var a = partition(registry, "a_source");
                var limited = partition(registry, "b_limited");
                var b = partition(registry, "c_target");
                var source = store(registry, a, budget, backend, catalog, 8192);
                var blocked = store(registry, limited, budget, backend, catalog, 512);
                var target = store(registry, b, budget, backend, catalog, 8192);
                var directory = new CitizenPartitionDirectory(registry);
                var arena = scope.allocateArena(1024).ok().toOptional().orElseThrow();
                assertTrue(directory.attach(a, catalog, arena, 8).isOk());
                assertTrue(directory.attach(limited, catalog, arena, 8).isOk());
                var original = directory.admit(a, settlements, CITIZEN, HOME).ok().toOptional().orElseThrow();
                assertTrue(registry.beginDrain(a));
                long before = budget.reservedBytes();
                var refused = directory.evacuate(a, 1, 2).ok().toOptional().orElseThrow();
                assertTrue(refused.moves().isEmpty());
                assertEquals(1, refused.remaining());
                assertEquals(new CitizenPartitionDirectory.MigrationRejected(PartitionMigrationError.DESTINATION_ALLOCATION_REJECTED),
                        refused.refusal().toOptional().orElseThrow());
                assertEquals(original, directory.referenceFor(CITIZEN).toOptional().orElseThrow());
                assertEquals(before, budget.reservedBytes());
                assertTrue(directory.attach(b, catalog, arena, 8).isOk());
                var moved = directory.evacuate(a, 1, 2).ok().toOptional().orElseThrow();
                assertEquals(0, moved.remaining());
                assertTrue(moved.refusal().isNone());
                assertEquals(1, moved.moves().size());
                var current = moved.moves().getFirst().current();
                assertEquals(b, registry.route(current).toOptional().orElseThrow());
                assertEquals(current, directory.referenceFor(CITIZEN).toOptional().orElseThrow());
                assertFalse(source.isLive(original));
                assertEquals(0, blocked.size());
                assertEquals(1, target.size());
                assertTrue(directory.remove(CITIZEN, current));
                for (var partition : List.of(a, limited, b)) {
                    assertTrue(directory.detach(partition));
                    assertTrue(registry.closeStorage(partition));
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void evacuationRetriesFullRegistryAndDoesNotRetryIncompatibleCatalog() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(65536);
            var catalog = catalog();
            try (var scope = new MemoryScope(budget, backend);
                    var settlements = SettlementRegistry.create(Map.of(WORLD,
                            new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))),
                            1, budget).ok().toOptional().orElseThrow()) {
                settlements.found(HOME, OTHER, WORLD, CENTER).ok().toOptional().orElseThrow();
                var registry = PartitionRegistry.allocate(scope.allocateArena(512).ok().toOptional().orElseThrow(), 4)
                        .ok().toOptional().orElseThrow();
                var source = partition(registry, "a_source");
                var full = partition(registry, "b_full");
                var compatible = partition(registry, "c_compatible");
                var incompatible = partition(registry, "d_incompatible");
                store(registry, source, budget, backend, catalog, 8192);
                registry.openStorage(full, budget, backend, 512, 1, catalog, 8192).ok().toOptional().orElseThrow();
                store(registry, compatible, budget, backend, catalog, 8192);
                var otherCatalog = catalog();
                store(registry, incompatible, budget, backend, otherCatalog, 8192);
                var directory = new CitizenPartitionDirectory(registry);
                var arena = scope.allocateArena(1024).ok().toOptional().orElseThrow();
                for (var partition : List.of(source, full, compatible)) {
                    assertTrue(directory.attach(partition, catalog, arena, 8).isOk());
                }
                var mover = directory.admit(source, settlements, CITIZEN, HOME).ok().toOptional().orElseThrow();
                var fixed = directory.admit(full, settlements, OTHER, HOME).ok().toOptional().orElseThrow();
                var third = new UUID(7, 8);
                var resident = directory.admit(compatible, settlements, third, HOME).ok().toOptional().orElseThrow();
                assertTrue(registry.beginDrain(source));
                assertTrue(directory.migrate(CITIZEN, full, 1)
                        .isErrAnd(e -> e.equals(new CitizenPartitionDirectory.MigrationRejected(PartitionMigrationError.DESTINATION_FULL))));
                assertEquals(mover, directory.referenceFor(CITIZEN).toOptional().orElseThrow());
                assertTrue(directory.attach(incompatible, otherCatalog, arena, 8).isOk());
                var refusal = directory.evacuate(source, 1, 1).ok().toOptional().orElseThrow();
                assertEquals(1, refusal.remaining());
                assertTrue(refusal.moves().isEmpty());
                assertEquals(new CitizenPartitionDirectory.MigrationRejected(PartitionMigrationError.INCOMPATIBLE_CATALOG),
                        refusal.refusal().toOptional().orElseThrow());
                assertEquals(mover, directory.referenceFor(CITIZEN).toOptional().orElseThrow());
                assertTrue(registry.beginDrain(incompatible));
                var report = directory.evacuate(source, 1, 1).ok().toOptional().orElseThrow();
                assertEquals(0, report.remaining());
                assertTrue(report.refusal().isNone());
                var moved = report.moves().getFirst().current();
                assertEquals(compatible, registry.route(moved).toOptional().orElseThrow());
                assertTrue(registry.route(mover).isNone());
                assertEquals(fixed, directory.referenceFor(OTHER).toOptional().orElseThrow());
                assertTrue(directory.remove(CITIZEN, moved));
                assertTrue(directory.remove(OTHER, fixed));
                assertTrue(directory.remove(third, resident));
                for (var partition : registry.snapshot()) {
                    assertTrue(directory.detach(partition));
                    assertTrue(registry.closeStorage(partition));
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void logicalPopulationLimitRemainsIndependentOfIndexAndRegistryCapacity() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var catalog = catalog();
            try (var scope = new MemoryScope(budget, backend);
                    var settlements = SettlementRegistry.create(Map.of(WORLD,
                            new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))),
                            1, budget).ok().toOptional().orElseThrow()) {
                settlements.found(HOME, OTHER, WORLD, CENTER).ok().toOptional().orElseThrow();
                var registry = PartitionRegistry.allocate(scope.allocateArena(512).ok().toOptional().orElseThrow(), 2)
                        .ok().toOptional().orElseThrow();
                var a = partition(registry, "a");
                var b = partition(registry, "b");
                var source = registry.openStorage(a, budget, backend, 65536, 512, catalog, 262144)
                        .ok().toOptional().orElseThrow();
                var target = registry.openStorage(b, budget, backend, 512, 1, catalog, 8192)
                        .ok().toOptional().orElseThrow();
                int bytes = CitizenIdentityIndex.memoryBytes(1024);
                var arena = scope.allocateArena(2 * bytes).ok().toOptional().orElseThrow();
                var directory = new CitizenPartitionDirectory(registry);
                assertTrue(directory.attach(a, catalog, arena, 1024).isOk());
                assertTrue(directory.attach(b, catalog, arena, 1024).isOk());
                var residents = new java.util.LinkedHashMap<UUID, EntityRef>();
                for (int i = 0; i < CitizenPopulation.MAX_ADMISSION_ROWS; i++) {
                    var id = new UUID(100, i);
                    residents.put(id, directory.admit(a, settlements, id, HOME).ok().toOptional().orElseThrow());
                }
                var other = directory.admit(b, settlements, OTHER, HOME).ok().toOptional().orElseThrow();
                long before = budget.reservedBytes();
                var newId = new UUID(101, 0);
                assertEquals(new CitizenPartitionDirectory.PopulationRejected(CitizenPopulation.Admission.CAPACITY),
                        directory.admit(a, settlements, newId, HOME).err().toOptional().orElseThrow());
                assertEquals(new CitizenPartitionDirectory.PopulationRejected(CitizenPopulation.Admission.CAPACITY),
                        directory.admitBalanced(settlements, newId, HOME).err().toOptional().orElseThrow());
                assertTrue(directory.migrate(OTHER, a, 1).isErrAnd(CitizenPartitionDirectory.Admission.CAPACITY::equals));
                assertTrue(directory.referenceFor(newId).isNone());
                assertEquals(other, directory.referenceFor(OTHER).toOptional().orElseThrow());
                residents.forEach((id, ref) -> assertEquals(ref, directory.referenceFor(id).toOptional().orElseThrow()));
                assertEquals(CitizenPopulation.MAX_ADMISSION_ROWS, source.size());
                assertEquals(1, target.size());
                assertEquals(before, budget.reservedBytes());
                assertTrue(directory.remove(OTHER, other));
                residents.forEach((id, ref) -> assertTrue(directory.remove(id, ref)));
                for (var partition : registry.snapshot()) {
                    assertTrue(directory.detach(partition));
                    assertTrue(registry.closeStorage(partition));
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void replacedRegistryCannotSilentlyReuseDirectoryBinding() {
        var budget = new MemoryBudget(65536);
        var catalog = catalog();
        try (var scope = new MemoryScope(budget, MemoryBackend.HEAP)) {
            var registry = PartitionRegistry.allocate(scope.allocateArena(256).ok().toOptional().orElseThrow(), 1)
                    .ok().toOptional().orElseThrow();
            var a = partition(registry, "a");
            store(registry, a, budget, MemoryBackend.HEAP, catalog, 8192);
            var directory = new CitizenPartitionDirectory(registry);
            var arena = scope.allocateArena(512).ok().toOptional().orElseThrow();
            assertTrue(directory.attach(a, catalog, arena, 8).isOk());
            assertTrue(registry.closeStorage(a));
            store(registry, a, budget, MemoryBackend.HEAP, catalog, 8192);
            assertFalse(directory.detach(a));
            assertThrows(IllegalStateException.class, () -> directory.referenceFor(CITIZEN));
            assertTrue(registry.closeStorage(a));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void routeGrowthIsExplicitAndDisabledForScanMode() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(4096);
            try (var scope = new MemoryScope(budget, backend)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(256).ok().toOptional().orElseThrow(), 2)
                        .ok().toOptional().orElseThrow();
                var destination = scope.allocateArena(512).ok().toOptional().orElseThrow();
                var directory = new CitizenPartitionDirectory(registry);
                assertEquals(CitizenPartitionDirectory.Admission.GLOBAL_INDEX_DISABLED,
                        directory.growGlobalRoutes(destination, 8).err().toOptional().orElseThrow());
                assertEquals(0, destination.usedBytes());
                assertTrue(directory.referenceFor(CITIZEN).isNone());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void globalRoutesPreflightExistingRowsAndTrackMigrationAtCapacity() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(65536);
            var catalog = catalog();
            try (var scope = new MemoryScope(budget, backend);
                    var settlements = SettlementRegistry.create(Map.of(WORLD,
                            new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))),
                            1, budget).ok().toOptional().orElseThrow()) {
                settlements.found(HOME, OTHER, WORLD, CENTER).ok().toOptional().orElseThrow();
                var registry = PartitionRegistry.allocate(scope.allocateArena(512).ok().toOptional().orElseThrow(), 3)
                        .ok().toOptional().orElseThrow();
                var a = partition(registry, "a");
                var b = partition(registry, "b");
                var c = partition(registry, "c");
                var source = store(registry, a, budget, backend, catalog, 8192);
                store(registry, b, budget, backend, catalog, 8192);
                var otherStore = store(registry, c, budget, backend, catalog, 8192);
                var first = new CitizenPopulation(source, catalog).admit(settlements, CITIZEN, HOME)
                        .ok().toOptional().orElseThrow();
                var other = new CitizenPopulation(otherStore, catalog).admit(settlements, OTHER, HOME)
                        .ok().toOptional().orElseThrow();
                var routes = CitizenIdentityIndex.allocate(scope.allocateArena(CitizenIdentityIndex.memoryBytes(2))
                        .ok().toOptional().orElseThrow(), 2).ok().toOptional().orElseThrow();
                var directory = new CitizenPartitionDirectory(registry, routes);
                var arena = scope.allocateArena(1024).ok().toOptional().orElseThrow();
                assertEquals(1, directory.attach(a, catalog, arena, 8).ok().toOptional().orElseThrow());
                assertEquals(0, directory.attach(b, catalog, arena, 8).ok().toOptional().orElseThrow());
                assertThrows(IllegalArgumentException.class, () -> new CitizenPartitionDirectory(registry, routes));
                assertEquals(a.handle(), routes.handle(CITIZEN));
                int before = arena.usedBytes();
                assertEquals(CitizenPartitionDirectory.Admission.GLOBAL_CAPACITY,
                        directory.attach(c, catalog, arena, 8).err().toOptional().orElseThrow());
                assertEquals(before, arena.usedBytes());
                assertEquals(CitizenPartitionDirectory.Admission.GLOBAL_CAPACITY,
                        directory.admit(b, settlements, OTHER, HOME).err().toOptional().orElseThrow());
                assertEquals(CitizenPartitionDirectory.Admission.GLOBAL_CAPACITY,
                        directory.admitBalanced(settlements, OTHER, HOME).err().toOptional().orElseThrow());
                assertEquals(first, directory.referenceFor(CITIZEN).toOptional().orElseThrow());
                assertTrue(directory.referenceFor(OTHER).isNone());
                var moved = directory.migrate(CITIZEN, b, 1).ok().toOptional().orElseThrow();
                assertEquals(b.handle(), routes.handle(CITIZEN));
                assertEquals(moved, directory.referenceFor(CITIZEN).toOptional().orElseThrow());
                assertTrue(registry.route(first).isNone());
                assertFalse(directory.remove(CITIZEN, first));
                assertTrue(directory.detach(a));
                assertTrue(registry.closeStorage(a));
                assertTrue(registry.unregister(a));
                assertTrue(directory.remove(CITIZEN, moved));
                assertEquals(0, routes.size());
                assertEquals(1, directory.attach(c, catalog, arena, 8).ok().toOptional().orElseThrow());
                assertEquals(other, directory.referenceFor(OTHER).toOptional().orElseThrow());
                assertEquals(c.handle(), routes.handle(OTHER));
                assertTrue(directory.remove(OTHER, other));
                assertEquals(0, routes.size());
                for (var partition : registry.snapshot()) {
                    assertTrue(directory.detach(partition));
                    assertTrue(registry.closeStorage(partition));
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void attachPreflightsExistingPopulationAndMemoryBeforePublication() {
        var budget = new MemoryBudget(32768);
        var catalog = catalog();
        try (var scope = new MemoryScope(budget, MemoryBackend.HEAP);
                var settlements = SettlementRegistry.create(Map.of(WORLD,
                        new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))),
                        1, budget).ok().toOptional().orElseThrow()) {
            settlements.found(HOME, OTHER, WORLD, CENTER).ok().toOptional().orElseThrow();
            var registry = PartitionRegistry.allocate(scope.allocateArena(256).ok().toOptional().orElseThrow(), 2)
                    .ok().toOptional().orElseThrow();
            var a = partition(registry, "a");
            var b = partition(registry, "b");
            var source = store(registry, a, budget, MemoryBackend.HEAP, catalog, 4096);
            var target = store(registry, b, budget, MemoryBackend.HEAP, catalog, 4096);
            var first = new CitizenPopulation(source, catalog).admit(settlements, CITIZEN, HOME).ok().toOptional().orElseThrow();
            var duplicate = new CitizenPopulation(target, catalog).admit(settlements, CITIZEN, HOME).ok().toOptional().orElseThrow();
            var second = new CitizenPopulation(target, catalog).admit(settlements, OTHER, HOME).ok().toOptional().orElseThrow();
            var directory = new CitizenPartitionDirectory(registry);
            var tiny = scope.allocateArena(8).ok().toOptional().orElseThrow();
            assertTrue(directory.attach(a, catalog, tiny, 8).isErrAnd(e -> e instanceof CitizenPartitionDirectory.AllocationRejected));
            assertEquals(0, tiny.usedBytes());
            var arena = scope.allocateArena(512).ok().toOptional().orElseThrow();
            assertEquals(1, directory.attach(a, catalog, arena, 8).ok().toOptional().orElseThrow());
            int before = arena.usedBytes();
            assertTrue(directory.attach(b, catalog, arena, 2).isErrAnd(CitizenPartitionDirectory.Admission.CAPACITY::equals));
            assertTrue(directory.attach(b, catalog, arena, 8).isErrAnd(CitizenPartitionDirectory.Admission.DUPLICATE::equals));
            assertEquals(before, arena.usedBytes());
            assertEquals(first, directory.referenceFor(CITIZEN).toOptional().orElseThrow());
            assertTrue(target.destroyLocal(duplicate.handle()));
            assertEquals(1, directory.attach(b, catalog, arena, 8).ok().toOptional().orElseThrow());
            assertEquals(second, directory.referenceFor(OTHER).toOptional().orElseThrow());
            assertTrue(source.destroyLocal(first.handle()));
            assertThrows(IllegalStateException.class, () -> directory.referenceFor(CITIZEN));
            assertTrue(registry.closeStorage(a));
            assertThrows(IllegalStateException.class, () -> directory.referenceFor(CITIZEN));
            assertTrue(target.destroyLocal(second.handle()));
            assertTrue(registry.closeStorage(b));
        }
        assertEquals(0, budget.reservedBytes());
    }
}
