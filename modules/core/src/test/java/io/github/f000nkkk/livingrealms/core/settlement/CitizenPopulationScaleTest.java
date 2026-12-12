package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EntityRef;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRef;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Real citizen identity rows, not synthetic ECS components or timing assertions. */
final class CitizenPopulationScaleTest {
    private static final UUID HOME = new UUID(1, 2);
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final int PER_PARTITION = 250;

    private static UUID citizen(int ordinal) {
        return new UUID(42, ordinal);
    }

    @Test
    void indexedPopulationSurvivesFullLifecycleOnBothBackends() {
        int count = Integer.getInteger("livingrealms.profile.citizens", 10_000);
        assertTrue(count == 10_000 || count == 100_000);
        int partitions = count / PER_PARTITION;
        int slots = Integer.highestOneBit(count - 1) * 4;
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(64L << 20);
            var builder = new ComponentTypeRegistry.Builder();
            builder.register(CitizenPopulation.SCHEMA).ok().toOptional().orElseThrow();
            var catalog = builder.build(Revision.INITIAL);
            try (var scope = new MemoryScope(budget, backend);
                    var settlements = SettlementRegistry.create(Map.of(WORLD,
                            new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))),
                            1, budget).ok().toOptional().orElseThrow()) {
                settlements.found(HOME, citizen(0), WORLD, new BlockPoint(0, 64, 0)).ok().toOptional().orElseThrow();
                var registry = PartitionRegistry.allocate(scope.allocateArena((partitions + 1) * 64)
                        .ok().toOptional().orElseThrow(), partitions + 1).ok().toOptional().orElseThrow();
                var routes = CitizenIdentityIndex.allocate(scope.allocateArena(CitizenIdentityIndex.memoryBytes(slots))
                        .ok().toOptional().orElseThrow(), slots).ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var pool = new CitizenPartitionPool(registry, budget, backend, catalog,
                        new CitizenPartitionPool.Configuration(256, 512, 32768, 65536), routes);
                var locations = new ArrayList<PartitionRef>(partitions);
                var refs = new EntityRef[count];
                long started = System.nanoTime();
                for (int part = 0; part < partitions; part++) {
                    var partition = pool.provision().ok().toOptional().orElseThrow();
                    locations.add(partition);
                    for (int row = 0; row < PER_PARTITION; row++) {
                        int ordinal = part * PER_PARTITION + row;
                        refs[ordinal] = pool.admitTo(partition, settlements, citizen(ordinal), HOME)
                                .ok().toOptional().orElseThrow();
                    }
                }
                long admitted = System.nanoTime();
                assertEquals(count, routes.size());
                assertEquals(partitions, registry.size());
                long populatedBytes = budget.reservedBytes();
                // Exact generation-qualified references for all residents, plus misses.
                for (int i = 0; i < count; i++) {
                    assertEquals(refs[i], pool.referenceFor(citizen(i)).toOptional().orElseThrow());
                    assertEquals(locations.get(i / PER_PARTITION).handle(), routes.handle(citizen(i)));
                    assertTrue(pool.referenceFor(new UUID(43, i)).isNone());
                }
                long verified = System.nanoTime();
                // One resident from every partition crosses into the next partition.
                for (int part = 0; part < partitions; part++) {
                    int ordinal = part * PER_PARTITION;
                    var previous = refs[ordinal];
                    var destination = locations.get((part + 1) % partitions);
                    var moved = pool.migrate(citizen(ordinal), destination, 32).ok().toOptional().orElseThrow();
                    assertTrue(registry.route(previous).isNone());
                    assertEquals(destination, registry.route(moved).toOptional().orElseThrow());
                    assertEquals(destination.handle(), routes.handle(citizen(ordinal)));
                    assertFalse(pool.remove(citizen(ordinal), previous));
                    refs[ordinal] = moved;
                }
                assertEquals(count, routes.size());
                assertEquals(count, registry.snapshot().stream()
                        .mapToInt(part -> registry.storage(part).toOptional().orElseThrow().size()).sum());
                for (int i = 0; i < count; i++) {
                    assertEquals(refs[i], pool.referenceFor(citizen(i)).toOptional().orElseThrow());
                }
                long migrated = System.nanoTime();
                // Interleaving identities avoids depending on insertion/deletion order.
                for (int parity = 0; parity < 2; parity++) {
                    for (int i = parity; i < count; i += 2) {
                        assertTrue(pool.remove(citizen(i), refs[i]));
                        assertTrue(pool.referenceFor(citizen(i)).isNone());
                        assertTrue(registry.route(refs[i]).isNone());
                    }
                }
                assertEquals(0, routes.size());
                assertEquals(partitions, pool.reclaimEmpty(partitions));
                assertEquals(0, registry.size());
                assertEquals(baseline, budget.reservedBytes());
                long cleaned = System.nanoTime();
                System.out.printf(java.util.Locale.ROOT,
                        "CITIZEN_SCALE backend=%s residents=%d partitions=%d migrated=%d populatedBytes=%d "
                                + "admitMs=%.3f lookupMs=%.3f migrateAndVerifyMs=%.3f cleanupMs=%.3f%n",
                        backend, count, partitions, partitions, populatedBytes,
                        (admitted - started) / 1e6, (verified - admitted) / 1e6,
                        (migrated - verified) / 1e6, (cleaned - migrated) / 1e6);
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
