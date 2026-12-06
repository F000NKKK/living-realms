package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.IntColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.SnapshotPublishStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Integrated owner runtime, independent state model, bounded jobs and session lifetime. */
final class SimulationSessionIntegrationTest {

    private static final int PARTITIONS = 3;
    private static final int PER_PARTITION = 64;
    private static final int CAPACITY = PER_PARTITION + 1;
    private static final int POPULATION = PARTITIONS * PER_PARTITION;
    private static final int CHUNK_CAPACITY = 8;
    private static final int DIRECTORY_BYTES = 256;
    private static final int REGISTRY_BYTES = 4096;
    private static final int COMMAND_BYTES = 128;
    private static final int COMMAND_CAPACITY = 2;
    private static final int JOB_LIMIT = 2;
    private static final int ROUNDS = 60;
    private static final int TIMEOUT_SECONDS = 10;
    private static final int VALUE_ORDINAL = 0;
    private static final int VALUE_FIELD = 0;
    private static final int RESULT_INCREMENT = 10;
    private static final long SEED = 20261206L;
    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");
    private static final NamespacedId UPDATE = new NamespacedId("livingrealms", "update");
    private static final NamespacedId REDUCE = new NamespacedId("livingrealms", "reduce");

    private record Citizen(int id, EntityRef ref) {}
    private record Region(PartitionRef ref, EcsStorage store, PartitionBackground background,
            Citizen[] citizens) {}

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(DATA, 1, List.of(
                new ComponentField(new NamespacedId("livingrealms", "value"), ArenaColumnType.INT))));
        return builder.build(Revision.INITIAL);
    }

    private static Region open(SimulationSession session, MemoryBackend backend, ComponentTypeRegistry catalog,
            ArchetypeLayout layout, int index, long storeLimit, int[] model) {
        var registry = session.registry();
        var ref = registry.register(new NamespacedId("livingrealms", "p" + index))
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var store = registry.openStorage(ref, session.memory(), backend, REGISTRY_BYTES, CAPACITY, catalog, storeLimit)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var arena = session.scope().allocateArena(COMMAND_BYTES)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var commands = store.allocateCommandBuffer(arena, COMMAND_CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var data = layout.signature();
        var empty = ArchetypeSignature.of(catalog, List.of());
        var query = store.prepareQuery(new QuerySpecification(data, empty, empty));
        var descriptor = new SystemDescriptor(UPDATE, new SystemAccess(data, data), Set.of());
        var plan = SystemExecutionPlan.build(SystemDependencyGraph.build(catalog, List.of(descriptor)));
        session.runtime().bind(ref, plan, Map.of(UPDATE, (tick, current) ->
                query.forEachChunk(chunk -> {
                    int rows = chunk.size();
                    for (int row = 0; row < rows; row++) {
                        chunk.setInt(row, VALUE_ORDINAL, VALUE_FIELD,
                                chunk.getInt(row, VALUE_ORDINAL, VALUE_FIELD) + 1);
                    }
                })), commands);
        var citizens = new Citizen[PER_PARTITION];
        for (int row = 0; row < PER_PARTITION; row++) {
            int id = index * PER_PARTITION + row;
            long handle = store.tryCreateLocal(layout, CHUNK_CAPACITY)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            model[id] = id;
            store.setInt(handle, VALUE_ORDINAL, VALUE_FIELD, id);
            citizens[row] = new Citizen(id, store.referenceLocal(handle)
                    .unwrapOrElse(() -> { throw new AssertionError(); }));
        }
        // Reserve the one extra migration row once, then retain its empty chunk.
        long spare = store.tryCreateLocal(layout, CHUNK_CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        assertTrue(store.destroyLocal(spare));
        var background = registry.openBackground(ref, session.memory(), backend, 1, session.workers(), 1);
        return new Region(ref, store, background, citizens);
    }

    private static void publish(Region region, Revision revision, IntColumn source) {
        var citizen = region.citizens()[0];
        source.set(0, region.store().getInt(citizen.ref().handle(), VALUE_ORDINAL, VALUE_FIELD));
        var publisher = region.background().publisher();
        assertEquals(SnapshotPublishStatus.PUBLISHED,
                publisher.publish(revision, source).unwrapOrElse(error -> { throw new AssertionError(error); }));
        publisher.reclaimReady();
    }

    private static SimulationJobOffer offer(Region region, int index, int round, Revision revision,
            List<EntityRef> applied) {
        var citizen = region.citizens()[0];
        var key = new ParallelTaskKey(round, REDUCE, index);
        var task = new ParallelIntTask(key, revision, (length, read) -> read.applyAsInt(0) + RESULT_INCREMENT);
        return new SimulationJobOffer(region.ref(), task, citizen.ref(), result -> {
            assertEquals(citizen.ref(), result.entity());
            region.store().setInt(result.entity().handle(), VALUE_ORDINAL, VALUE_FIELD,
                    Math.toIntExact(result.result().value()));
            applied.add(result.entity());
        });
    }

    private static void exchange(PartitionRegistry registry, Region first, Region second) {
        var a = first.citizens()[0];
        var b = second.citizens()[1];
        var movedA = registry.migrate(a.ref(), second.ref(), CHUNK_CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var movedB = registry.migrate(b.ref(), first.ref(), CHUNK_CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        assertTrue(registry.route(a.ref()).isNone());
        assertTrue(registry.route(b.ref()).isNone());
        first.citizens()[0] = new Citizen(b.id(), movedB);
        second.citizens()[1] = new Citizen(a.id(), movedA);
    }

    private static void waitForWorker(ParallelSnapshotJob job) throws Exception {
        job.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (!job.isQuiescent() && System.nanoTime() - deadline < 0) {
            LockSupport.parkNanos(1);
        }
        assertTrue(job.isQuiescent());
    }

    private static void verify(PartitionRegistry registry, List<Region> regions, int[] model) {
        var seen = new boolean[POPULATION];
        for (var region : regions) {
            assertEquals(PER_PARTITION, region.store().size());
            for (var citizen : region.citizens()) {
                assertFalse(seen[citizen.id()]);
                seen[citizen.id()] = true;
                assertTrue(registry.route(citizen.ref()).isSomeAnd(region.ref()::equals));
                assertEquals(model[citizen.id()],
                        region.store().getInt(citizen.ref().handle(), VALUE_ORDINAL, VALUE_FIELD));
            }
        }
        for (boolean live : seen) {
            assertTrue(live);
        }
    }

    @Test
    void ownerRuntimeCompletesBoundedCyclesRejectsStaleProposalsAndClosesSession() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var catalog = catalog();
            var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(DATA)));
            long chunkBytes = (CAPACITY / CHUNK_CAPACITY) * layout.endOffset(0, CHUNK_CAPACITY)
                    + layout.endOffset(0, CAPACITY % CHUNK_CAPACITY);
            long storeLimit = REGISTRY_BYTES + chunkBytes;
            long baseline = DIRECTORY_BYTES + PARTITIONS * (storeLimit + COMMAND_BYTES) + Integer.BYTES;
            var memory = new MemoryBudget(baseline + (PARTITIONS + 1L) * Integer.BYTES);
            var session = SimulationSession.open(memory, backend, DIRECTORY_BYTES,
                    PARTITIONS, JOB_LIMIT, JOB_LIMIT, JOB_LIMIT);
            var registry = session.registry();
            var runtime = session.runtime();
            var regions = new ArrayList<Region>();
            var model = new int[POPULATION];
            var source = session.scope().allocateIntArray(1).unwrapOrElse(error -> { throw new AssertionError(error); });
            var random = new Random(SEED);
            int merges = 0;
            int stale = 0;
            try {
                for (int part = 0; part < PARTITIONS; part++) {
                    regions.add(open(session, backend, catalog, layout, part, storeLimit, model));
                }
                assertEquals(baseline, memory.reservedBytes());
                for (int round = 0; round < ROUNDS; round++) {
                    var revision = new Revision(2L * round);
                    var applied = new ArrayList<EntityRef>();
                    var offers = new ArrayList<SimulationJobOffer>();
                    for (int part = 0; part < PARTITIONS; part++) {
                        var region = regions.get(part);
                        publish(region, revision, source);
                        offers.add(offer(region, part, round, revision, applied));
                    }
                    Collections.shuffle(offers, random);
                    int firstIndex = round * JOB_LIMIT % PARTITIONS;
                    int secondIndex = (firstIndex + 1) % PARTITIONS;
                    var first = regions.get(firstIndex);
                    var second = regions.get(secondIndex);
                    var dispatched = runtime.schedule(offers, JOB_LIMIT);
                    assertEquals(List.of(first.ref(), second.ref()), dispatched.stream()
                            .map(value -> value.offer().partition()).toList());
                    assertEquals(JOB_LIMIT, registry.backgroundActiveCount());
                    for (var dispatch : dispatched) {
                        waitForWorker(dispatch.outcome().unwrapOrElse(error -> { throw new AssertionError(error); }));
                    }
                    var firstTarget = first.citizens()[0];
                    var secondTarget = second.citizens()[0];
                    int mode = round % 3;
                    if (mode == 0) {
                        publish(second, new Revision(2L * round + 1), source);
                    } else if (mode == 1) {
                        exchange(registry, second, first);
                    }
                    // First quota consumes one result. Reaping frees both slots,
                    // but the second completed proposal stays owned by the runtime.
                    var resultOnly = runtime.tick(0, 1);
                    assertEquals(2L * round, resultOnly.tick());
                    assertEquals(new SimulationJobReport(1, 0, 0, 1), resultOnly.jobs());
                    assertEquals(JOB_LIMIT, resultOnly.reapedJobs());
                    assertEquals(List.of(), resultOnly.completed());
                    assertEquals(0, registry.backgroundActiveCount());
                    assertFalse(runtime.hasPending(first.ref()));
                    assertTrue(runtime.hasPending(second.ref()));
                    model[firstTarget.id()] += RESULT_INCREMENT;
                    merges++;
                    verify(registry, regions, model);

                    // The second result is consumed before systems execute.
                    var updated = runtime.tick(JOB_LIMIT, 1);
                    assertEquals(2L * round + 1, updated.tick());
                    boolean valid = mode == 2;
                    assertEquals(new SimulationJobReport(valid ? 1 : 0, valid ? 0 : 1, 0, 0), updated.jobs());
                    assertEquals(List.of(first.ref(), second.ref()), updated.completed().stream()
                            .map(SimulationTickReport.PartitionTick::partition).toList());
                    if (valid) {
                        model[secondTarget.id()] += RESULT_INCREMENT;
                        merges++;
                        assertEquals(List.of(firstTarget.ref(), secondTarget.ref()), applied);
                    } else {
                        stale++;
                        assertEquals(List.of(firstTarget.ref()), applied);
                    }
                    for (var region : List.of(first, second)) {
                        for (var citizen : region.citizens()) {
                            model[citizen.id()]++;
                        }
                    }
                    assertFalse(runtime.hasPending(second.ref()));
                    verify(registry, regions, model);
                    assertEquals(baseline + (long) PARTITIONS * Integer.BYTES, memory.reservedBytes());
                }
                assertEquals(80, merges);
                assertEquals(40, stale);
                assertFalse(runtime.isFailed());
                session.beginStop();
                assertTrue(session.awaitWorkers(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                assertFalse(session.pollStop()); // No implicit deletion.
                verify(registry, regions, model);
            } finally {
                session.beginStop();
                assertTrue(session.awaitWorkers(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                var empty = ArchetypeSignature.of(catalog, List.of());
                var query = new QuerySpecification(layout.signature(), empty, empty);
                for (var ref : registry.snapshot()) {
                    registry.storage(ref).match(store -> {
                        long[] handles = new long[store.size()];
                        assertEquals(handles.length, store.copyMatchingHandles(query, handles, 0));
                        for (long handle : handles) {
                            assertTrue(store.destroyLocal(handle));
                        }
                        return true;
                    }, () -> false);
                }
                assertTrue(session.pollStop());
            }
            assertEquals(0, memory.reservedBytes());
        }
    }
}
