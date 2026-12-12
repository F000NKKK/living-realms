package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.ecs.PartitionRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenDemographicScaleTest {
    private static final UUID HOME = new UUID(1, 2);
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final long SEED = 918273L;
    private static final int PARTITION_ROWS = 250;

    @TempDir Path directory;

    private static boolean large() {
        return Boolean.getBoolean("livingrealms.profile.demography");
    }

    private static UUID parent(boolean mother, int index) {
        return new UUID(mother ? 10 : 11, index);
    }

    private static CitizenPosition.State founder(boolean mother, int index) {
        var id = parent(mother, index);
        return new CitizenPosition.State(new CitizenPopulation.Identity(id, HOME), none(),
                some(CitizenGenetics.founder(SEED, id)),
                some(new CitizenLifeProfile(mother ? CitizenLifeProfile.Sex.FEMALE : CitizenLifeProfile.Sex.MALE,
                        -25L * 365)), some(new CitizenLineage.Founder()));
    }

    private static CitizenSpatialArchive.Snapshot initial(int pairs) {
        var partitions = new ArrayList<CitizenSpatialArchive.Partition>();
        for (boolean mother : new boolean[]{true, false}) {
            for (int base = 0; base < pairs; base += PARTITION_ROWS) {
                var rows = new ArrayList<CitizenPosition.State>();
                for (int i = base; i < Math.min(base + PARTITION_ROWS, pairs); i++) {
                    rows.add(founder(mother, i));
                }
                partitions.add(new CitizenSpatialArchive.Partition(none(), rows));
            }
        }
        var events = new ArrayList<CitizenBirthEvent>();
        for (int i = 0; i < pairs; i++) {
            events.add(CitizenBirthEvent.schedule(HOME, parent(true, i), parent(false, i), 0));
        }
        return new CitizenSpatialArchive.Snapshot(16, partitions, 0, events);
    }

    private static Map<UUID, CitizenPosition.State> residents(CitizenSpatialArchive.Snapshot snapshot) {
        var rows = new HashMap<UUID, CitizenPosition.State>();
        for (var partition : snapshot.partitions()) {
            for (var state : partition.citizens()) {
                assertNull(rows.put(state.identity().citizen(), state));
            }
        }
        return rows;
    }

    private static void retire(CitizenSpatialPool.ActiveCheckpoint active, PartitionRegistry registry)
            throws IOException {
        var pool = active.pool();
        for (var id : residents(active.snapshot()).keySet()) {
            assertTrue(pool.remove(id, pool.referenceFor(id).toOptional().orElseThrow()));
            assertTrue(pool.referenceFor(id).isNone());
        }
        int count = registry.size();
        assertEquals(count, pool.reclaimEmpty(count));
        active.demography().close();
        pool.closeManagedRoutes();
        assertEquals(0, registry.size());
    }

    @Test
    void crossPartitionBirthsAndCheckpointRoundTripAtScale() throws IOException {
        int pairs = large() ? 5000 : 500;
        var start = initial(pairs);
        var file = directory.resolve("population.lrsp");
        CitizenSpatialArchive.save(file, start);
        assertEquals(start, CitizenSpatialArchive.load(file));
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(64L << 20);
            var catalog = CitizenDemographicStorageTest.completeCatalog();
            try (var scope = new MemoryScope(budget, backend);
                    var settlements = SettlementRegistry.create(Map.of(WORLD,
                            new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))),
                            1, budget).ok().toOptional().orElseThrow()) {
                settlements.found(HOME, parent(true, 0), WORLD, new BlockPoint(0, 64, 0)).ok().toOptional().orElseThrow();
                int capacity = start.partitions().size() * 2 + 4;
                var registry = PartitionRegistry.allocate(scope.allocateArena(capacity * 64)
                        .ok().toOptional().orElseThrow(), capacity).ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var config = new CitizenPartitionPool.Configuration(256, 512, 32768, 262144);
                var routing = new CitizenSpatialPool.RouteConfiguration(2, 65536);
                long began = System.nanoTime();
                var active = CitizenSpatialPool.restoreManagedCheckpoint(start, settlements, registry,
                        budget, backend, catalog, config, pairs, routing).ok().toOptional().orElseThrow();
                long restored = System.nanoTime();
                var pool = active.pool();
                var state = active.demography();
                assertEquals(pairs, state.pendingCount());
                assertEquals(start.births(), state.snapshot());
                for (var event : start.births()) {
                    assertNotEquals(registry.route(pool.referenceFor(event.mother()).toOptional().orElseThrow()),
                            registry.route(pool.referenceFor(event.father()).toOptional().orElseThrow()));
                }
                state.advanceTo(CitizenBirthEvent.GESTATION_DAYS);
                // Inspect every event once with resources unavailable; retain all reservations.
                var retry = state.processBirths(pool, settlements, SEED, pairs, ignored -> false);
                assertEquals(new CitizenBirthQueue.Report(pairs, 0, 0, pairs), retry);
                assertEquals(start.births(), state.snapshot());
                long retried = System.nanoTime();
                int born = 0;
                while (born < pairs) {
                    int batch = Math.min(127, pairs - born);
                    var report = state.processBirths(pool, settlements, SEED, batch, ignored -> true);
                    assertEquals(batch, report.inspected());
                    assertEquals(batch, report.completed());
                    assertEquals(0, report.cancelled());
                    born += batch;
                    assertEquals(pairs - born, report.remaining());
                }
                long completed = System.nanoTime();
                assertEquals(0, state.pendingCount());
                var checkpoint = active.snapshot();
                var all = residents(checkpoint);
                assertEquals(pairs * 3, all.size());
                for (int i = 0; i < pairs; i++) {
                    var mother = founder(true, i);
                    var father = founder(false, i);
                    var event = start.births().get(i);
                    assertEquals(mother, all.get(event.mother()));
                    assertEquals(father, all.get(event.father()));
                    var child = all.get(event.id());
                    assertNotNull(child);
                    assertEquals(HOME, child.identity().settlement());
                    assertEquals(some(CitizenGenetics.inherit(SEED, event.id(),
                            mother.genome().toOptional().orElseThrow(), father.genome().toOptional().orElseThrow())),
                            child.genome());
                    assertEquals(some(new CitizenLineage.Parents(event.mother(), event.father())), child.lineage());
                    assertEquals(event.dueDay(), child.life().toOptional().orElseThrow().birthDay());
                    assertTrue(child.position().isNone());
                    assertFalse(state.reserves(event.id()));
                }
                long populatedBytes = budget.reservedBytes();
                var saved = directory.resolve("born-" + backend + ".lrsp");
                CitizenSpatialArchive.save(saved, checkpoint);
                assertEquals(checkpoint, CitizenSpatialArchive.load(saved));
                retire(active, registry);
                assertEquals(baseline, budget.reservedBytes());
                var reloaded = CitizenSpatialPool.restoreManagedCheckpoint(CitizenSpatialArchive.load(saved),
                        settlements, registry, budget, backend, catalog, config, pairs, routing)
                        .ok().toOptional().orElseThrow();
                assertEquals(all, residents(reloaded.snapshot()));
                assertEquals(0, reloaded.demography().pendingCount());
                assertEquals(CitizenBirthEvent.GESTATION_DAYS, reloaded.demography().day());
                retire(reloaded, registry);
                assertEquals(baseline, budget.reservedBytes());
                System.out.printf(java.util.Locale.ROOT,
                        "DEMOGRAPHY_SCALE backend=%s parents=%d births=%d populatedBytes=%d restoreMs=%.3f "
                                + "retryMs=%.3f birthMs=%.3f%n", backend, pairs * 2, pairs, populatedBytes,
                        (restored - began) / 1e6, (retried - restored) / 1e6, (completed - retried) / 1e6);
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void largeQueueRecyclesAllSlotsAndPreservesInspectionOrder() {
        int count = large() ? 100_000 : 10_000;
        for (var backend : MemoryBackend.values()) {
            int bytes = CitizenBirthQueue.memoryBytes(count);
            var budget = new MemoryBudget(bytes);
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(bytes).ok().toOptional().orElseThrow();
                var queue = CitizenBirthQueue.allocate(arena, count).ok().toOptional().orElseThrow();
                var events = new ArrayList<CitizenBirthEvent>(count);
                long begin = System.nanoTime();
                for (int i = 0; i < count; i++) {
                    var event = CitizenBirthEvent.schedule(HOME, parent(true, i), parent(false, i), 0);
                    events.add(event);
                    assertTrue(queue.schedule(event).isOk());
                }
                long admitted = System.nanoTime();
                assertEquals(CitizenBirthQueue.Rejection.CAPACITY, queue.schedule(
                        CitizenBirthEvent.schedule(HOME, parent(true, count), parent(false, count), 0))
                        .err().toOptional().orElseThrow());
                assertEquals(new CitizenBirthQueue.Report(count, 0, 0, count),
                        queue.process(0, count, event -> fail("Future event")));
                assertEquals(events, queue.snapshot());
                for (var event : events) assertTrue(queue.containsId(event.id()));
                long checked = System.nanoTime();
                int[] next = {0};
                assertEquals(new CitizenBirthQueue.Report(count, count / 2, count / 2, 0),
                        queue.process(280, count, event -> {
                            int ordinal = next[0]++;
                            assertEquals(events.get(ordinal), event);
                            return (ordinal & 1) == 0 ? CitizenBirthQueue.Outcome.COMPLETED : CitizenBirthQueue.Outcome.CANCELLED;
                        }));
                for (var event : events) assertFalse(queue.containsId(event.id()));
                for (int i = count - 1; i >= 0; i--) assertTrue(queue.schedule(events.get(i)).isOk());
                assertEquals(events.reversed(), queue.snapshot());
                assertEquals(count, queue.process(280, count, event -> CitizenBirthQueue.Outcome.COMPLETED).completed());
                assertEquals(0, queue.size());
                assertEquals(bytes, arena.usedBytes());
                assertEquals(bytes, budget.reservedBytes());
                System.out.printf(java.util.Locale.ROOT,
                        "BIRTH_QUEUE_SCALE backend=%s events=%d bytes=%d scheduleMs=%.3f verifyMs=%.3f recycleMs=%.3f%n",
                        backend, count, bytes, (admitted - begin) / 1e6,
                        (checked - admitted) / 1e6, (System.nanoTime() - checked) / 1e6);
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
