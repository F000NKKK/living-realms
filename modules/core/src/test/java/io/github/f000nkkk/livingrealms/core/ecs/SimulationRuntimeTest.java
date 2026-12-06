package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SimulationRuntimeTest {

    private static final NamespacedId SYSTEM = new NamespacedId("livingrealms", "update");
    private static final NamespacedId TAG = new NamespacedId("livingrealms", "tag");
    private static final int DIRECTORY_BYTES = 256;
    private static final int COMMAND_BYTES = 128;
    private static final int STORE_BYTES = 512;
    private static final int STORE_LIMIT = 1024;
    private static final int PARTITIONS = 3;
    private static final int COMMAND_CAPACITY = 2;
    private static final int TIMEOUT_SECONDS = 10;

    private record Attached(PartitionRef ref, EcsStorage store, StructuralCommandBuffer commands) {}

    private static final class Fixture implements AutoCloseable {
        final MemoryBudget memory = new MemoryBudget(DIRECTORY_BYTES
                + PARTITIONS * (2L * COMMAND_BYTES + STORE_LIMIT));
        final MemoryScope scope;
        final PartitionRegistry registry;
        final ComponentTypeRegistry catalog;
        final SystemExecutionPlan plan;
        final ArchetypeLayout empty;
        final MemoryBackend backend;

        Fixture(MemoryBackend backend) {
            this.backend = backend;
            scope = new MemoryScope(memory, backend);
            var arena = scope.allocateArena(DIRECTORY_BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            registry = PartitionRegistry.allocate(arena, PARTITIONS)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var builder = new ComponentTypeRegistry.Builder();
            builder.register(new ComponentSchema(TAG, 1, List.of()));
            catalog = builder.build(Revision.INITIAL);
            var signature = ArchetypeSignature.of(catalog, List.of());
            empty = new ArchetypeLayout(signature);
            var descriptor = new SystemDescriptor(SYSTEM, new SystemAccess(signature, signature), Set.of());
            plan = SystemExecutionPlan.build(SystemDependencyGraph.build(catalog, List.of(descriptor)));
        }

        Attached open(String name) {
            return attach(registry.register(new NamespacedId("livingrealms", name))
                    .unwrapOrElse(error -> { throw new AssertionError(error); }));
        }

        Attached attach(PartitionRef ref) {
            var store = registry.openStorage(ref, memory, backend, STORE_BYTES, 2, catalog, STORE_LIMIT)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var arena = scope.allocateArena(COMMAND_BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var commands = store.allocateCommandBuffer(arena, COMMAND_CAPACITY)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            return new Attached(ref, store, commands);
        }

        void bind(SimulationRuntime runtime, Attached attached, EcsSystem system) {
            runtime.bind(attached.ref(), plan, Map.of(SYSTEM, system), attached.commands());
        }

        @Override
        public void close() {
            for (var ref : registry.snapshot()) {
                assertTrue(registry.beginDrain(ref));
                assertTrue(registry.pollDrain(ref));
                assertTrue(registry.closeStorage(ref));
                assertTrue(registry.unregister(ref));
            }
            scope.close();
            assertEquals(0, memory.reservedBytes());
        }
    }

    private static List<PartitionRef> completed(SimulationTickReport report) {
        return report.completed().stream().map(SimulationTickReport.PartitionTick::partition).toList();
    }

    @Test
    void boundedTicksRotateThroughActiveBindingsAndIgnoreReplacedAttachments() {
        for (var backend : MemoryBackend.values()) {
            try (var f = new Fixture(backend)) {
                var runtime = new SimulationRuntime(f.registry);
                assertThrows(NullPointerException.class, () -> new SimulationRuntime(null));
                assertFalse(runtime.isFailed());
                assertThrows(IllegalArgumentException.class, () -> runtime.tick(-1));
                var empty = runtime.tick(0);
                assertEquals(0, empty.tick());
                assertEquals(0, empty.eligiblePartitions());
                assertEquals(0, empty.reapedJobs());
                assertEquals(List.of(), empty.completed());
                var c = f.open("c");
                var a = f.open("a");
                var b = f.open("b");
                var calls = new ArrayList<String>();
                f.bind(runtime, c, (tick, store) -> calls.add("c" + tick));
                f.bind(runtime, a, (tick, store) -> calls.add("a" + tick));
                f.bind(runtime, b, (tick, store) -> calls.add("b" + tick));
                assertThrows(IllegalStateException.class, () -> f.bind(runtime, a, (tick, store) -> {}));
                assertEquals(List.of(), completed(runtime.tick(0)));
                var first = runtime.tick(2);
                assertEquals(2, first.tick());
                assertEquals(3, first.eligiblePartitions());
                assertEquals(List.of(a.ref(), b.ref()), completed(first));
                assertEquals(new SystemTickReport(1, new StructuralCommandReport(0, 0, 0, 0)),
                        first.completed().getFirst().report());
                assertThrows(UnsupportedOperationException.class, () -> first.completed().clear());
                assertEquals(List.of(c.ref(), a.ref()), completed(runtime.tick(2)));
                assertTrue(f.registry.beginDrain(b.ref()));
                assertEquals(List.of(c.ref(), a.ref()), completed(runtime.tick(10)));
                assertTrue(f.registry.closeStorage(b.ref()));
                assertThrows(IllegalArgumentException.class, () -> f.bind(runtime, b, (tick, store) -> {}));
                var reopened = f.attach(b.ref());
                assertEquals(List.of(c.ref(), a.ref()), completed(runtime.tick(10)));
                f.bind(runtime, reopened, (tick, store) -> calls.add("new-b" + tick));
                assertEquals(List.of(reopened.ref()), completed(runtime.tick(1)));
                assertTrue(runtime.unbind(reopened.ref()));
                assertFalse(runtime.unbind(reopened.ref()));
                assertTrue(f.registry.closeStorage(reopened.ref()));
                assertTrue(f.registry.unregister(reopened.ref()));
                var replacement = f.open("b");
                f.bind(runtime, replacement, (tick, store) -> calls.add("replacement" + tick));
                assertFalse(runtime.unbind(b.ref()));
                assertEquals(List.of(c.ref(), a.ref(), replacement.ref()), completed(runtime.tick(3)));
                assertEquals(List.of("a2", "b2", "c3", "a3", "c4", "a4", "c5", "a5",
                        "new-b6", "c7", "a7", "replacement7"), calls);
                assertFalse(runtime.isFailed());
            }
        }
    }

    @Test
    void bindValidatesBuffersAndDrainingStateAndPlaybackRunsBeforeNextPartition() {
        try (var f = new Fixture(MemoryBackend.HEAP)) {
            var runtime = new SimulationRuntime(f.registry);
            var a = f.open("a");
            var b = f.open("b");
            var c = f.open("c");
            assertThrows(IllegalArgumentException.class, () ->
                    runtime.bind(a.ref(), f.plan, Map.of(SYSTEM, (tick, store) -> {}), b.commands()));
            assertTrue(a.commands().tryDestroy(-1L));
            assertThrows(IllegalStateException.class, () -> f.bind(runtime, a, (tick, store) -> {}));
            a.commands().clear();
            assertTrue(f.registry.beginDrain(c.ref()));
            assertThrows(IllegalStateException.class, () -> f.bind(runtime, c, (tick, store) -> {}));
            long handle = a.store().tryCreateLocal(f.empty, 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            f.bind(runtime, a, (tick, store) -> {
                assertTrue(store.isLiveLocal(handle));
                assertTrue(a.commands().tryDestroy(handle));
                assertThrows(IllegalStateException.class, () -> runtime.tick(1));
                assertThrows(IllegalStateException.class, () -> runtime.unbind(a.ref()));
            });
            f.bind(runtime, b, (tick, store) -> assertFalse(a.store().isLiveLocal(handle)));
            var report = runtime.tick(2);
            assertEquals(List.of(a.ref(), b.ref()), completed(report));
            assertEquals(1, report.completed().getFirst().report().structural().changed());
            assertEquals(0, a.commands().size());
            assertFalse(runtime.isFailed());
        }
    }

    @Test
    void zeroBudgetStillReapsActuallyCompletedWork() throws Exception {
        try (var f = new Fixture(MemoryBackend.HEAP)) {
            var runtime = new SimulationRuntime(f.registry);
            var a = f.open("a");
            var pool = new SystemWorkerPool(1, COMMAND_CAPACITY);
            try {
                var background = f.registry.openBackground(a.ref(), f.memory, f.backend,
                        1, pool, COMMAND_CAPACITY);
                var task = new ParallelIntTask(new ParallelTaskKey(0, SYSTEM, 0), Revision.INITIAL,
                        (length, read) -> { throw new AssertionError("No published input"); });
                var job = background.jobs().trySubmit(task)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertTrue(job.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS).isNone());
                var barrier = new FutureTask<>(() -> 0);
                pool.execute(barrier);
                barrier.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                assertTrue(job.isQuiescent());
                assertEquals(1, f.registry.backgroundActiveCount());
                var report = runtime.tick(0);
                assertEquals(1, report.reapedJobs());
                assertEquals(0, f.registry.backgroundActiveCount());
                assertEquals(List.of(), report.completed());
                assertEquals(0, runtime.tick(0).reapedJobs());
            } finally {
                pool.shutdown();
                assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
        }
    }

    @Test
    void jobRuntimeAppliesOnlyCurrentEntityResultsWithinIndependentQuota() throws Exception {
        for (var backend : MemoryBackend.values()) {
            try (var f = new Fixture(backend)) {
                var runtime = new SimulationRuntime(f.registry);
                var a = f.open("a");
                var b = f.open("b");
                var c = f.open("c");
                var pool = new SystemWorkerPool(1, PARTITIONS);
                var gate = new java.util.concurrent.CountDownLatch(1);
                var started = new java.util.concurrent.CountDownLatch(1);
                var source = f.scope.allocateIntArray(1)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var applied = new ArrayList<EntityRef>();
                var handles = new ArrayList<Long>();
                var backgrounds = new ArrayList<PartitionBackground>();
                var targets = new ArrayList<EntityRef>();
                var parts = List.of(a, b, c);
                try {
                    for (var part : parts) {
                        f.bind(runtime, part, (tick, store) -> {});
                        long handle = part.store().tryCreateLocal(f.empty, 2)
                                .unwrapOrElse(error -> { throw new AssertionError(error); });
                        handles.add(handle);
                        targets.add(part.store().referenceLocal(handle)
                                .unwrapOrElse(() -> { throw new AssertionError(); }));
                        var background = f.registry.openBackground(part.ref(), f.memory, backend, 1, pool, 1);
                        backgrounds.add(background);
                        source.set(0, 7);
                        publish(background, Revision.INITIAL, source);
                    }
                    var first = proposal(a, targets.get(0), 0, Revision.INITIAL, applied);
                    var second = proposal(b, targets.get(1), 1, Revision.INITIAL, applied);
                    var third = proposal(c, targets.get(2), 2, Revision.INITIAL, applied);
                    assertFalse(runtime.hasPending(a.ref()));
                    assertThrows(IllegalArgumentException.class, () -> runtime.tick(0, -1));
                    assertThrows(IllegalArgumentException.class, () -> runtime.schedule(List.of(first), -1));
                    assertThrows(IllegalArgumentException.class, () -> runtime.schedule(List.of(first, first), 2));
                    assertEquals(List.of(), runtime.schedule(List.of(first), 0));
                    pool.execute(() -> {
                        started.countDown();
                        try {
                            if (!gate.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                                throw new AssertionError("Gate timeout");
                            }
                        } catch (InterruptedException failure) {
                            Thread.currentThread().interrupt();
                            throw new AssertionError(failure);
                        }
                    });
                    assertTrue(started.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                    var dispatched = runtime.schedule(List.of(third, second, first), PARTITIONS);
                    assertEquals(PARTITIONS, dispatched.size());
                    assertTrue(dispatched.stream().allMatch(value -> value.outcome().isOk()));
                    assertTrue(runtime.hasPending(a.ref()));
                    assertFalse(runtime.hasPending(new PartitionRef(java.util.UUID.randomUUID(),
                            a.ref().handle(), a.ref().name())));
                    assertThrows(IllegalStateException.class, () -> runtime.schedule(List.of(first), 1));
                    assertEquals(new SimulationJobReport(0, 0, 0, 3), runtime.tick(0, 3).jobs());
                    publish(backgrounds.get(1), new Revision(1), source);
                    assertEquals(new SimulationJobReport(0, 1, 0, 2), runtime.tick(0, 1).jobs());
                    assertEquals(3, f.registry.backgroundActiveCount());
                    gate.countDown();
                    for (var dispatch : dispatched) {
                        var job = dispatch.outcome().unwrapOrElse(error -> { throw new AssertionError(error); });
                        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
                        while (!job.isQuiescent() && System.nanoTime() - deadline < 0) {
                            java.util.concurrent.locks.LockSupport.parkNanos(1);
                        }
                        assertTrue(job.isQuiescent());
                    }
                    assertTrue(c.store().destroyLocal(handles.get(2)));
                    assertEquals(new SimulationJobReport(0, 0, 0, 2), runtime.tick(0, 0).jobs());
                    assertEquals(new SimulationJobReport(1, 0, 0, 1), runtime.tick(0, 1).jobs());
                    assertEquals(List.of(targets.getFirst()), applied);
                    assertEquals(new SimulationJobReport(0, 1, 0, 0), runtime.tick(0, 1).jobs());
                    assertEquals(0, f.registry.backgroundActiveCount());

                    var broken = new SimulationJobOffer(a.ref(),
                            new ParallelIntTask(new ParallelTaskKey(2, SYSTEM, 0), Revision.INITIAL,
                                    (length, read) -> { throw new IllegalStateException("Kernel failed"); }),
                            targets.getFirst(), result -> { throw new AssertionError("Failed job applied"); });
                    runtime.schedule(List.of(broken), 1);
                    var marker = new FutureTask<>(() -> 0);
                    pool.execute(marker);
                    marker.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                    assertEquals(new SimulationJobReport(0, 0, 1, 0), runtime.tick(0, 1).jobs());
                    runtime.schedule(List.of(first), 1);
                    assertTrue(runtime.unbind(a.ref()));
                    assertFalse(runtime.hasPending(a.ref()));
                    assertThrows(IllegalArgumentException.class, () -> runtime.schedule(List.of(first), 1));
                    f.bind(runtime, a, (tick, store) -> {});
                    var old = new PartitionRef(java.util.UUID.randomUUID(), a.ref().handle(), a.ref().name());
                    assertFalse(runtime.hasPending(old));
                    var foreign = new SimulationJobOffer(old, first.task(), first.target(), first.apply());
                    assertThrows(IllegalArgumentException.class, () -> runtime.schedule(List.of(foreign), 1));
                    assertEquals(List.of(targets.getFirst()), applied);
                } finally {
                    gate.countDown();
                    pool.shutdown();
                    assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                    for (int i = 0; i < handles.size(); i++) {
                        var part = parts.get(i);
                        if (part.store().isLiveLocal(handles.get(i))) {
                            assertTrue(part.store().destroyLocal(handles.get(i)));
                        }
                    }
                }
            }
        }
    }

    @Test
    void workerRejectionDoesNotRetainProposalAndApplyFailureStopsRuntime() throws Exception {
        try (var f = new Fixture(MemoryBackend.HEAP)) {
            var runtime = new SimulationRuntime(f.registry);
            var a = f.open("a");
            var b = f.open("b");
            var pool = new SystemWorkerPool(1, COMMAND_CAPACITY);
            var release = new java.util.concurrent.CountDownLatch(1);
            var started = new java.util.concurrent.CountDownLatch(1);
            var source = f.scope.allocateIntArray(1)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var failure = new AssertionError("Injected apply failure");
            long first = a.store().tryCreateLocal(f.empty, 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            long second = b.store().tryCreateLocal(f.empty, 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            try {
                for (var part : List.of(a, b)) {
                    f.bind(runtime, part, (tick, store) -> {});
                    var background = f.registry.openBackground(part.ref(), f.memory, f.backend, 1, pool, 1);
                    publish(background, Revision.INITIAL, source);
                }
                var target = a.store().referenceLocal(first).unwrapOrElse(() -> { throw new AssertionError(); });
                var other = b.store().referenceLocal(second).unwrapOrElse(() -> { throw new AssertionError(); });
                var task = new ParallelIntTask(new ParallelTaskKey(0, SYSTEM, 0), Revision.INITIAL,
                        (length, read) -> read.applyAsInt(0));
                var broken = new SimulationJobOffer(a.ref(), task, target, result -> { throw failure; });
                var suffix = new SimulationJobOffer(b.ref(), task, other, result -> {
                    throw new AssertionError("Suffix applied");
                });
                pool.execute(() -> {
                    started.countDown();
                    try {
                        assertTrue(release.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(interrupted);
                    }
                });
                assertTrue(started.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                for (int i = 0; i < COMMAND_CAPACITY; i++) {
                    pool.execute(() -> {});
                }
                var rejected = runtime.schedule(List.of(broken), 1).getFirst().outcome();
                assertEquals(io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err(
                        ParallelJobRejection.WORKER_REJECTED), rejected);
                assertFalse(runtime.hasPending(a.ref()));
                assertEquals(0, f.registry.backgroundActiveCount());
                release.countDown();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
                var marker = new FutureTask<>(() -> 0);
                while (true) {
                    try {
                        pool.execute(marker);
                        break;
                    } catch (java.util.concurrent.RejectedExecutionException busy) {
                        assertTrue(System.nanoTime() - deadline < 0);
                        Thread.yield();
                    }
                }
                marker.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                // Admission cursor advanced on worker rejection. Submit A alone
                // first to make callback disposition order independent of it.
                var accepted = runtime.schedule(List.of(broken), 1).getFirst().outcome()
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var next = runtime.schedule(List.of(suffix), 1).getFirst().outcome()
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                for (var job : List.of(accepted, next)) {
                    job.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                    deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
                    while (!job.isQuiescent() && System.nanoTime() - deadline < 0) {
                        java.util.concurrent.locks.LockSupport.parkNanos(1);
                    }
                    assertTrue(job.isQuiescent());
                }
                assertSame(failure, assertThrows(AssertionError.class, () -> runtime.tick(0, 2)));
                assertTrue(runtime.isFailed());
                assertFalse(runtime.hasPending(a.ref()));
                assertFalse(runtime.hasPending(b.ref()));
                assertThrows(IllegalStateException.class, () -> runtime.schedule(List.of(broken), 1));
            } finally {
                release.countDown();
                pool.shutdown();
                assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                assertTrue(a.store().destroyLocal(first));
                assertTrue(b.store().destroyLocal(second));
            }
        }
    }

    private static void publish(PartitionBackground background, Revision revision,
            io.github.f000nkkk.livingrealms.foundation.memory.IntColumn source) {
        assertEquals(io.github.f000nkkk.livingrealms.foundation.memory.SnapshotPublishStatus.PUBLISHED,
                background.publisher().publish(revision, source)
                        .unwrapOrElse(error -> { throw new AssertionError(error); }));
        background.publisher().reclaimReady();
    }

    private static SimulationJobOffer proposal(Attached partition, EntityRef target, int index,
            Revision revision, List<EntityRef> applied) {
        var key = new ParallelTaskKey(1, SYSTEM, index);
        return new SimulationJobOffer(partition.ref(), new ParallelIntTask(key, revision,
                (length, read) -> read.applyAsInt(0)), target, result -> {
                    assertEquals(7L, result.result().value());
                    applied.add(result.entity());
                });
    }

    @Test
    void failureStopsSuffixDiscardsSystemCommandsAndRequiresNewCoordinator() throws Exception {
        try (var f = new Fixture(MemoryBackend.NATIVE)) {
            var runtime = new SimulationRuntime(f.registry);
            var a = f.open("a");
            var b = f.open("b");
            var c = f.open("c");
            var calls = new ArrayList<String>();
            var failure = new AssertionError("Injected system failure");
            long handle = b.store().tryCreateLocal(f.empty, 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            f.bind(runtime, a, (tick, store) -> calls.add("a"));
            f.bind(runtime, b, (tick, store) -> {
                assertTrue(b.commands().tryDestroy(handle));
                throw failure;
            });
            f.bind(runtime, c, (tick, store) -> calls.add("c"));
            var foreign = new FutureTask<>(() -> assertThrows(WrongThreadException.class, () -> runtime.tick(1)));
            var thread = new Thread(foreign);
            thread.start();
            foreign.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertFalse(runtime.isFailed());
            assertSame(failure, assertThrows(AssertionError.class, () -> runtime.tick(3)));
            assertEquals(List.of("a"), calls);
            assertEquals(0, b.commands().size());
            assertTrue(b.store().isLiveLocal(handle));
            assertTrue(runtime.isFailed());
            assertThrows(IllegalStateException.class, () -> runtime.tick(1));
            assertThrows(IllegalStateException.class, () -> runtime.unbind(a.ref()));
            assertTrue(b.store().destroyLocal(handle));
        }
    }
}
