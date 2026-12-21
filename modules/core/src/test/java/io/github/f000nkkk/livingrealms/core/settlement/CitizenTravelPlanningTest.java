package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenTravelPlanningTest {
    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final UUID THIRD = new UUID(0, 3);
    private static final Cuboid TERRITORY = new Cuboid(point(-4, 60), point(4, 68));

    private static BlockPoint point(int x, int y) { return new BlockPoint(x, y, 0); }

    @Test
    void shortCrossLevelAndOutOfBudgetGoalsDoNotPreferAFirstSnapshot() {
        var origin = point(-3, 64);
        assertFalse(CitizenTravelPlanning.prefersInitialSnapshot(CitizenRouteTask.start(origin, point(1, 64))));
        assertFalse(CitizenTravelPlanning.prefersInitialSnapshot(CitizenRouteTask.start(origin, point(3, 65))));
        assertFalse(CitizenTravelPlanning.prefersInitialSnapshot(new CitizenRouteTask(origin, point(3, 64), 5)));
        assertFalse(CitizenTravelPlanning.prefersInitialSnapshot(CitizenRouteTask.start(
                new BlockPoint(Integer.MIN_VALUE, 64, Integer.MIN_VALUE),
                new BlockPoint(Integer.MAX_VALUE, 64, Integer.MAX_VALUE))));
        assertTrue(CitizenTravelPlanning.prefersInitialSnapshot(new CitizenRouteTask(origin, point(3, 64), 6)));
    }

    @Test
    void retryCapturesOnlyCellsThatStillFitItsRemainingSteps() {
        var wide = new Cuboid(new BlockPoint(-16, 60, -16), new BlockPoint(16, 68, 16));
        var memory = new MemoryBudget(64 * 1024);
        var start = point(0, 64);
        var goal = point(2, 64);
        var visited = new HashSet<BlockPoint>();
        Predicate<BlockPoint> standing = position -> {
            visited.add(position);
            return !position.equals(point(1, 64));
        };
        try (var planning = new CitizenTravelPlanning(Thread::startVirtualThread, () -> 0L)) {
            var impossible = new CitizenRouteTask(start, goal, 1);
            assertFalse(planning.pulse(FIRST, impossible, wide, memory, standing).waiting());
            assertTrue(visited.isEmpty());
            assertEquals(0, memory.reservedBytes());

            var noRoomToDetour = new CitizenRouteTask(start, goal, 3);
            assertTrue(await(planning, FIRST, noRoomToDetour, wide, memory, standing).witness().isEmpty());
            assertEquals(Set.of(start, point(1, 64), goal), visited);

            visited.clear();
            var possible = new CitizenRouteTask(start, goal, 4);
            var witness = await(planning, FIRST, possible, wide, memory, standing).witness();
            assertEquals(5, witness.size());
            assertEquals(start, witness.getFirst());
            assertEquals(goal, witness.getLast());
            assertFalse(witness.contains(point(1, 64)));
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void twoFirstPlansRemainAdmittedAndTheSecondCanFinishBeforeTheFirst() throws Exception {
        var queue = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(64 * 1024);
        var first = CitizenRouteTask.start(point(-3, 64), point(3, 64));
        var second = CitizenRouteTask.start(point(3, 64), point(-3, 64));
        assertTrue(CitizenTravelPlanning.prefersInitialSnapshot(first));
        assertTrue(CitizenTravelPlanning.prefersInitialSnapshot(second));
        try (var planning = new CitizenTravelPlanning(queue::add, () -> 0L)) {
            assertTrue(planning.pulse(FIRST, first, TERRITORY, memory, p -> true).waiting());
            assertTrue(planning.pulse(SECOND, second, TERRITORY, memory, p -> true).waiting());
            planning.retain((resident, task) -> CitizenTravelPlanning.prefersInitialSnapshot(task));
            assertEquals(2, queue.size());
            Thread.ofVirtual().start(queue.removeLast()).join();
            var solved = planning.pulse(SECOND, second, TERRITORY, memory, p -> {
                throw new AssertionError("an already captured route must not reread the world");
            });
            assertFalse(solved.waiting());
            assertEquals(second.expected(), solved.witness().getFirst());
            assertEquals(second.goal(), solved.witness().getLast());
            assertTrue(planning.pulse(FIRST, first, TERRITORY, memory, p -> true).waiting());
            Thread.ofVirtual().start(queue.removeFirst()).join();
            assertEquals(first.goal(), planning.pulse(FIRST, first, TERRITORY, memory, p -> true)
                    .witness().getLast());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void aCompletedWitnessExpiresBeforeOwnerAdmissionWithoutAffectingAnotherResident() throws Exception {
        var queue = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(64 * 1024);
        var clock = new AtomicLong();
        var first = CitizenRouteTask.start(point(-3, 64), point(3, 64));
        var second = CitizenRouteTask.start(point(3, 64), point(-3, 64));
        try (var planning = new CitizenTravelPlanning(queue::add, clock::get)) {
            assertTrue(planning.pulse(FIRST, first, TERRITORY, memory, p -> true).waiting());
            Thread.ofVirtual().start(queue.remove()).join();
            clock.set(TimeUnit.SECONDS.toNanos(5));
            assertTrue(planning.pulse(SECOND, second, TERRITORY, memory, p -> true).waiting());
            Thread.ofVirtual().start(queue.remove()).join();

            var stale = planning.pulse(FIRST, first, TERRITORY, memory, p -> fail("no stale terrain read"));
            assertFalse(stale.waiting());
            assertTrue(stale.witness().isEmpty(), "an old snapshot must fall back to live search");
            var fresh = planning.pulse(SECOND, second, TERRITORY, memory, p -> fail("no duplicate capture"));
            assertFalse(fresh.waiting());
            assertEquals(second.goal(), fresh.witness().getLast());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void overdueWorkerLeavesTheResidentFreeButRetainsItsSlotUntilItQuiesces() throws Exception {
        var queue = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(64 * 1024);
        var clock = new AtomicLong();
        var task = CitizenRouteTask.start(point(-3, 64), point(3, 64));
        try (var planning = new CitizenTravelPlanning(queue::add, clock::get)) {
            try {
                assertTrue(planning.pulse(FIRST, task, TERRITORY, memory, p -> true).waiting());
                clock.set(TimeUnit.SECONDS.toNanos(4));
                assertTrue(planning.pulse(SECOND, task, TERRITORY, memory, p -> true).waiting());
                clock.set(TimeUnit.SECONDS.toNanos(5) - 1);
                var held = memory.reservedBytes();
                assertTrue(planning.pulse(FIRST, task, TERRITORY, memory, p -> fail("no re-read")).waiting());
                clock.incrementAndGet();
                var fallback = planning.pulse(FIRST, task, TERRITORY, memory, p -> fail("no recapture"));
                assertFalse(fallback.waiting(), "native fallback should not wait for an expired worker");
                assertTrue(fallback.witness().isEmpty());
                assertTrue(planning.pulse(FIRST, task, TERRITORY, memory, p -> fail("retired")).waiting());
                assertTrue(planning.pulse(THIRD, task, TERRITORY, memory, p -> fail("capacity full")).waiting());
                assertEquals(held, memory.reservedBytes());
                assertEquals(2, queue.size());

                Thread.ofVirtual().start(queue.removeFirst()).join();
                planning.retain((resident, current) -> true);
                assertTrue(memory.reservedBytes() < held);
                assertTrue(planning.pulse(THIRD, task, TERRITORY, memory, p -> true).waiting());
                Thread.ofVirtual().start(queue.removeFirst()).join();
                assertEquals(task.goal(), planning.pulse(SECOND, task, TERRITORY, memory,
                        p -> fail("other resident keeps its world snapshot")).witness().getLast());
            } finally {
                while (!queue.isEmpty()) Thread.ofVirtual().start(queue.removeFirst()).join();
            }
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void virtualPlannerMayQuiesceAfterTheOwnerFallsBackWithoutBlockingAnotherResident() throws Exception {
        var clock = new AtomicLong();
        var enteredSolver = new CountDownLatch(1);
        var releaseSolver = new CountDownLatch(1);
        var firstWorker = new AtomicReference<Thread>();
        var launches = new java.util.concurrent.atomic.AtomicInteger();
        var memory = new MemoryBudget(64 * 1024);
        var task = CitizenRouteTask.start(point(-3, 64), point(3, 64));
        try (var planning = new CitizenTravelPlanning(operation -> {
            int order = launches.getAndIncrement();
            Thread.ofVirtual().start(() -> {
                if (order == 0) firstWorker.set(Thread.currentThread());
                operation.run();
            });
        }, () -> {
            if (Thread.currentThread() == firstWorker.get()) {
                enteredSolver.countDown();
                try {
                    if (!releaseSolver.await(5, TimeUnit.SECONDS)) {
                        throw new AssertionError("owner did not release first planner");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(interrupted);
                }
            }
            return clock.get();
        })) {
            try {
                assertTrue(planning.pulse(FIRST, task, TERRITORY, memory, p -> true).waiting());
                assertTrue(enteredSolver.await(2, TimeUnit.SECONDS));
                assertTrue(firstWorker.get().isVirtual());

                clock.set(TimeUnit.SECONDS.toNanos(4));
                assertTrue(planning.pulse(SECOND, task, TERRITORY, memory, p -> true).waiting());
                clock.set(TimeUnit.SECONDS.toNanos(5));
                var fallback = planning.pulse(FIRST, task, TERRITORY, memory, p -> fail("no extra terrain read"));
                assertFalse(fallback.waiting());
                assertTrue(fallback.witness().isEmpty());
                assertTrue(planning.pulse(THIRD, task, TERRITORY, memory, p -> fail("both slots still owned"))
                        .waiting());
                assertEquals(2, launches.get());

                assertEquals(task.goal(), await(planning, SECOND, task, memory, p -> fail("no recapture"))
                        .witness().getLast());
                assertTrue(memory.reservedBytes() > 0, "expired solver retains its own LRMS lease");
            } finally {
                releaseSolver.countDown();
            }
            firstWorker.get().join();
            planning.retain((resident, current) -> true);
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void aForeignThreadCannotCaptureRetireOrCancelOwnerPlans() throws Exception {
        var queue = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(64 * 1024);
        var task = CitizenRouteTask.start(point(-2, 64), point(2, 64));
        try (var planning = new CitizenTravelPlanning(queue::add, () -> 0L)) {
            assertTrue(planning.pulse(FIRST, task, TERRITORY, memory, p -> true).waiting());
            long reserved = memory.reservedBytes();
            try {
                java.util.concurrent.CompletableFuture.runAsync(() -> {
                    var invalid = CitizenRouteTask.start(point(0, 64), point(0, 65));
                    assertThrows(IllegalStateException.class, () -> planning.pulse(SECOND, invalid,
                            TERRITORY, memory, p -> fail("foreign terrain read")));
                    assertThrows(IllegalStateException.class, () -> planning.retain(
                            (id, current) -> fail("foreign route validation")));
                    assertThrows(IllegalStateException.class, planning::close);
                }, Thread::startVirtualThread).get(2, TimeUnit.SECONDS);
                assertEquals(reserved, memory.reservedBytes());
            } finally {
                Thread.ofVirtual().start(queue.remove()).join();
            }
            assertEquals(task.goal(), planning.pulse(FIRST, task, TERRITORY, memory,
                    p -> fail("captured terrain must not be reread")).witness().getLast());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void twoResidentsCanSolveIndependentlyAndCancellationDoesNotOverAdmit() throws Exception {
        var owner = Thread.currentThread();
        var entered = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        var memory = new MemoryBudget(64 * 1024);
        var first = CitizenRouteTask.start(point(-3, 64), point(3, 64));
        var second = CitizenRouteTask.start(point(3, 64), point(-3, 64));
        var third = CitizenRouteTask.start(point(-2, 64), point(2, 64));
        Predicate<BlockPoint> standing = position -> {
            assertSame(owner, Thread.currentThread());
            return true;
        };
        var workerThread = new AtomicReference<Thread>();
        try (var planning = new CitizenTravelPlanning(operation -> Thread.ofVirtual().start(() -> {
            workerThread.set(Thread.currentThread());
            entered.countDown();
            try {
                release.await(3, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                operation.run();
            }
        }), System::nanoTime)) {
            try {
                for (int i = 0; i < 10 && entered.getCount() != 0; i++) {
                    assertTrue(planning.pulse(FIRST, first, TERRITORY, memory, standing).waiting());
                    assertTrue(planning.pulse(SECOND, second, TERRITORY, memory, standing).waiting());
                    Thread.sleep(2);
                }
                assertTrue(entered.await(1, TimeUnit.SECONDS));
                assertNotSame(owner, workerThread.get());
                planning.retain((resident, task) -> true);
                planning.retain((resident, task) -> resident.equals(SECOND));
                assertTrue(planning.pulse(FIRST, first, TERRITORY, memory, standing).waiting());
                planning.retain((resident, task) -> resident.equals(SECOND));
                long beforeThird = memory.reservedBytes();
                assertTrue(planning.pulse(THIRD, third, TERRITORY, memory, standing).waiting());
                assertEquals(beforeThird, memory.reservedBytes());
            } finally {
                release.countDown();
            }
            var completed = await(planning, SECOND, second, memory, standing);
            assertEquals(second.expected(), completed.witness().getFirst());
            assertEquals(second.goal(), completed.witness().getLast());
            planning.retain((resident, task) -> false);
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void unsupportedGeometryFallsBackEvenWhileOtherResidentsOwnBothSlots() throws Exception {
        var queue = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(64 * 1024);
        var task = CitizenRouteTask.start(point(-2, 64), point(2, 64));
        var wide = new Cuboid(point(-20, 60), point(20, 68));
        try (var planning = new CitizenTravelPlanning(queue::add, () -> 0L)) {
            try {
                assertTrue(planning.pulse(FIRST, task, TERRITORY, memory, p -> true).waiting());
                assertTrue(planning.pulse(SECOND, task, TERRITORY, memory, p -> true).waiting());
                assertEquals(2, queue.size());
                long reserved = memory.reservedBytes();
                var outside = CitizenRouteTask.start(point(0, 64), point(5, 64));
                var beyondWindow = CitizenRouteTask.start(point(0, 64), point(9, 64));
                var low = CitizenRouteTask.start(point(0, 60), point(1, 60));
                var high = CitizenRouteTask.start(point(0, 68), point(1, 68));
                for (var invalid : java.util.List.of(outside, beyondWindow, low, high)) {
                    var territory = invalid == outside ? TERRITORY : wide;
                    var result = planning.pulse(THIRD, invalid, territory, memory,
                            p -> fail("Unsupported geometry must not read terrain"));
                    assertFalse(result.waiting());
                    assertTrue(result.witness().isEmpty());
                    assertEquals(reserved, memory.reservedBytes());
                    assertEquals(2, queue.size());
                }
                assertTrue(planning.pulse(THIRD, task, TERRITORY, memory,
                        p -> fail("A valid third plan must wait for a slot")).waiting());
            } finally {
                while (!queue.isEmpty()) Thread.ofVirtual().start(queue.remove()).join();
            }
            assertEquals(task.goal(), planning.pulse(FIRST, task, TERRITORY, memory,
                    p -> fail("Do not reread completed terrain")).witness().getLast());
            assertEquals(task.goal(), planning.pulse(SECOND, task, TERRITORY, memory,
                    p -> fail("Do not reread completed terrain")).witness().getLast());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void blockedWalkGoalFallsBackWithoutOccupyingAnotherResidentsWorkerSlot() {
        var launches = new java.util.concurrent.atomic.AtomicInteger();
        var memory = new MemoryBudget(64 * 1024);
        var task = CitizenRouteTask.start(point(-3, 64), point(3, 64));
        var next = CitizenRouteTask.start(point(3, 64), point(-3, 64));
        try (var planning = new CitizenTravelPlanning(operation -> {
            launches.incrementAndGet();
            Thread.startVirtualThread(operation);
        }, () -> 0L)) {
            for (var blocked : java.util.List.of(task.expected(), task.goal())) {
                var inspected = new java.util.ArrayList<BlockPoint>();
                var unavailable = planning.pulse(FIRST, task, TERRITORY, memory, p -> {
                    inspected.add(p);
                    return !p.equals(blocked);
                });
                assertFalse(unavailable.waiting(), "a blocked endpoint needs a live fallback");
                assertTrue(unavailable.witness().isEmpty());
                assertEquals(blocked.equals(task.expected()) ? java.util.List.of(task.expected())
                        : java.util.List.of(task.expected(), task.goal()), inspected,
                        "do not scan the rest of the terrain once an endpoint rules out this walk");
                assertEquals(0, launches.get());
                assertEquals(0, memory.reservedBytes());
            }
            assertEquals(next.goal(), await(planning, SECOND, next, memory, p -> true)
                    .witness().getLast());
            // Same order and destination can be tried again once available.
            assertEquals(task.goal(), await(planning, FIRST, task, memory, p -> true)
                    .witness().getLast());
            assertEquals(2, launches.get());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void sameResidentUsesOnlyItsCurrentRouteAndOutsideRoutesFallBack() {
        var memory = new MemoryBudget(64 * 1024);
        try (var planning = new CitizenTravelPlanning()) {
            var task = CitizenRouteTask.start(point(-2, 64), point(2, 64));
            var changed = CitizenRouteTask.start(task.expected(), point(3, 64));
            Predicate<BlockPoint> separated = p -> p.equals(task.expected()) || p.equals(task.goal());
            assertTrue(planning.pulse(FIRST, task, TERRITORY, memory, separated).waiting());
            assertTrue(planning.pulse(FIRST, changed, TERRITORY, memory, p -> false).waiting());
            var none = await(planning, FIRST, task, memory, separated);
            assertTrue(none.witness().isEmpty());
            assertFalse(planning.pulse(FIRST, CitizenRouteTask.start(point(0, 64), point(0, 65)),
                    TERRITORY, memory, p -> false).waiting());
            assertFalse(planning.pulse(FIRST, changed, TERRITORY, new MemoryBudget(0), p -> false).waiting());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void releasesUnsubmittedCapturesOnExpiryReplacementAndShutdown() {
        var clock = new AtomicLong();
        var wide = new Cuboid(new BlockPoint(-8, 60, -8), new BlockPoint(8, 68, 8));
        var memory = new MemoryBudget(64 * 1024);
        var task = CitizenRouteTask.start(point(-2, 64), point(2, 64));
        try (var planning = new CitizenTravelPlanning(Thread::startVirtualThread, clock::get)) {
            assertFalse(planning.pulse(FIRST, CitizenRouteTask.start(point(0, 64), point(0, 64)),
                    wide, memory, p -> true).waiting());
            assertFalse(planning.pulse(FIRST, CitizenRouteTask.start(point(-10, 64), point(0, 64)),
                    wide, memory, p -> true).waiting());
            assertTrue(planning.pulse(FIRST, task, wide, memory, p -> true).waiting());
            planning.retain((resident, current) -> false);
            assertEquals(0, memory.reservedBytes());
            assertTrue(planning.pulse(FIRST, task, wide, memory, p -> true).waiting());
            clock.set(TimeUnit.SECONDS.toNanos(6));
            assertFalse(planning.pulse(FIRST, task, wide, memory, p -> true).waiting());
            assertEquals(0, memory.reservedBytes());
            assertTrue(planning.pulse(FIRST, task, wide, memory, p -> true).waiting());
            assertTrue(memory.reservedBytes() > 0);
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void expiryDuringCaptureReleasesTheSlotBeforeSubmittingOrWaiting() {
        var clock = new AtomicLong();
        var launches = new java.util.concurrent.atomic.AtomicInteger();
        var memory = new MemoryBudget(64 * 1024);
        var task = new CitizenRouteTask(point(-2, 64), point(2, 64), 6);
        try (var planning = new CitizenTravelPlanning(operation -> {
            launches.incrementAndGet();
            Thread.startVirtualThread(operation);
        }, clock::get)) {
            // Expire at the first endpoint or the final sampled cell of the seven-cell strip.
            for (var expiryAt : java.util.List.of(task.expected(), point(3, 64))) {
                var inspected = new java.util.ArrayList<BlockPoint>();
                var result = planning.pulse(FIRST, task, TERRITORY, memory, p -> {
                    inspected.add(p);
                    if (p.equals(expiryAt)) clock.addAndGet(TimeUnit.SECONDS.toNanos(5));
                    return true;
                });
                assertFalse(result.waiting());
                assertTrue(result.witness().isEmpty());
                assertEquals(expiryAt, inspected.getLast());
                assertEquals(expiryAt.equals(task.expected()) ? 1 : 7, inspected.size());
                assertEquals(0, launches.get());
                assertEquals(0, memory.reservedBytes());
            }
            assertEquals(task.goal(), await(planning, FIRST, task, memory, p -> true).witness().getLast());
            assertEquals(task.goal(), await(planning, SECOND, task, memory, p -> true).witness().getLast());
            assertEquals(2, launches.get());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void aRejectedWorkerDoesNotRetainTheSnapshot() {
        var memory = new MemoryBudget(64 * 1024);
        var task = CitizenRouteTask.start(point(-2, 64), point(2, 64));
        try (var planning = new CitizenTravelPlanning(
                operation -> { throw new RejectedExecutionException(); }, () -> 0L)) {
            assertThrows(RejectedExecutionException.class,
                    () -> planning.pulse(FIRST, task, TERRITORY, memory, p -> true));
            assertEquals(0, memory.reservedBytes());
        }
    }

    @Test
    void aFailedTerrainReadReleasesItsReservationImmediately() {
        var memory = new MemoryBudget(64 * 1024);
        var task = CitizenRouteTask.start(point(-2, 64), point(2, 64));
        try (var planning = new CitizenTravelPlanning(Thread::startVirtualThread, () -> 0L)) {
            assertThrows(IllegalStateException.class, () -> planning.pulse(FIRST, task, TERRITORY, memory,
                    p -> { throw new IllegalStateException("terrain unavailable"); }));
            assertEquals(0, memory.reservedBytes());
            assertEquals(task.goal(), await(planning, FIRST, task, memory, p -> true).witness().getLast());
        }
    }

    @Test
    void aFailedWorkerClearsItsSlotBothWhenPollingAndWhenRetiring() throws Exception {
        for (boolean retire : new boolean[] {false, true}) {
            var queue = new ArrayDeque<Runnable>();
            var owner = Thread.currentThread();
            var fail = new AtomicBoolean(true);
            var memory = new MemoryBudget(64 * 1024);
            var task = CitizenRouteTask.start(point(-2, 64), point(2, 64));
            var changed = CitizenRouteTask.start(task.expected(), point(3, 64));
            try (var planning = new CitizenTravelPlanning(queue::add, () -> {
                if (Thread.currentThread() != owner && fail.getAndSet(false)) {
                    throw new IllegalStateException("worker clock failed");
                }
                return 0L;
            })) {
                assertTrue(planning.pulse(FIRST, task, TERRITORY, memory, p -> true).waiting());
                Thread.ofVirtual().start(queue.remove()).join();
                assertThrows(java.util.concurrent.CompletionException.class, () -> {
                    if (retire) planning.retain((resident, current) -> false);
                    else planning.pulse(FIRST, task, TERRITORY, memory, p -> true);
                });
                assertEquals(0, memory.reservedBytes());
                assertTrue(planning.pulse(FIRST, changed, TERRITORY, memory, p -> true).waiting());
                Thread.ofVirtual().start(queue.remove()).join();
                assertEquals(changed.goal(),
                        planning.pulse(FIRST, changed, TERRITORY, memory, p -> true).witness().getLast());
            }
        }
    }

    @Test
    void reportedFailureFallsBackWithoutInterruptingAnotherResidentsPlan() throws Exception {
        var queue = new ArrayDeque<Runnable>();
        var reported = new java.util.ArrayList<UUID>();
        var memory = new MemoryBudget(64 * 1024);
        var task = CitizenRouteTask.start(point(-2, 64), point(2, 64));
        var owner = Thread.currentThread();
        var failWorker = new AtomicBoolean(true);
        try (var planning = new CitizenTravelPlanning(queue::add, () -> {
            if (Thread.currentThread() != owner && failWorker.getAndSet(false)) {
                throw new IllegalStateException("worker clock failed");
            }
            return 0L;
        }, (resident, failure) -> {
            assertSame(owner, Thread.currentThread());
            reported.add(resident);
        })) {
            assertTrue(planning.pulse(FIRST, task, TERRITORY, memory, p -> true).waiting());
            assertTrue(planning.pulse(SECOND, task, TERRITORY, memory, p -> true).waiting());
            while (!queue.isEmpty()) Thread.ofVirtual().start(queue.remove()).join();
            var fallback = planning.pulse(FIRST, task, TERRITORY, memory, p -> true);
            assertFalse(fallback.waiting());
            assertTrue(fallback.witness().isEmpty());
            assertEquals(task.goal(), planning.pulse(SECOND, task, TERRITORY, memory, p -> true)
                    .witness().getLast());
            var failedRead = planning.pulse(THIRD, task, TERRITORY, memory,
                    p -> { throw new IllegalStateException("terrain unavailable"); });
            assertFalse(failedRead.waiting());
            assertTrue(failedRead.witness().isEmpty());
            assertEquals(java.util.List.of(FIRST, THIRD), reported);
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void retiringAFailedWorkerNotifiesOnceAndPreservesTheOtherResident() throws Exception {
        var queue = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(64 * 1024);
        var task = CitizenRouteTask.start(point(-2, 64), point(2, 64));
        var owner = Thread.currentThread();
        var failWorker = new AtomicBoolean(true);
        var reported = new java.util.ArrayList<UUID>();
        try (var planning = new CitizenTravelPlanning(queue::add, () -> {
            if (Thread.currentThread() != owner && failWorker.getAndSet(false)) {
                throw new IllegalStateException("cancelled worker failed");
            }
            return 0L;
        }, (resident, failure) -> {
            assertSame(owner, Thread.currentThread());
            reported.add(resident);
        })) {
            assertTrue(planning.pulse(FIRST, task, TERRITORY, memory, p -> true).waiting());
            assertTrue(planning.pulse(SECOND, task, TERRITORY, memory, p -> true).waiting());
            while (!queue.isEmpty()) Thread.ofVirtual().start(queue.remove()).join();
            planning.retain((resident, current) -> resident.equals(SECOND));
            planning.retain((resident, current) -> resident.equals(SECOND));
            assertEquals(java.util.List.of(FIRST), reported);
            assertEquals(task.goal(), planning.pulse(SECOND, task, TERRITORY, memory,
                    p -> fail("retirement must not recapture terrain")).witness().getLast());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void fatalSnapshotErrorsDoNotMasqueradeAsLiveFallbacksOrLeakLeases() throws Exception {
        var memory = new MemoryBudget(64 * 1024);
        var task = CitizenRouteTask.start(point(-2, 64), point(2, 64));
        var fatal = new AssertionError("snapshot invariant failed");
        try (var planning = new CitizenTravelPlanning((resident, failure) ->
                fail("fatal terrain failure was converted to a fallback", failure))) {
            assertSame(fatal, assertThrows(AssertionError.class, () ->
                    planning.pulse(FIRST, task, TERRITORY, memory, p -> { throw fatal; })));
            assertEquals(0, memory.reservedBytes());
        }

        var queue = new ArrayDeque<Runnable>();
        var owner = Thread.currentThread();
        try (var planning = new CitizenTravelPlanning(queue::add, () -> {
            if (Thread.currentThread() != owner) throw fatal;
            return 0L;
        }, (resident, failure) -> fail("fatal worker failure was converted to a fallback", failure))) {
            assertTrue(planning.pulse(SECOND, task, TERRITORY, memory, p -> true).waiting());
            Thread.ofVirtual().start(queue.remove()).join();
            assertSame(fatal, assertThrows(AssertionError.class, () -> planning.pulse(
                    SECOND, task, TERRITORY, memory, p -> fail("failed worker still occupied its slot"))));
            assertEquals(0, memory.reservedBytes());
        }
    }

    @Test
    void shutdownAlsoDrainsAnUnobservedSuccessfulWorker() throws Exception {
        var queue = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(64 * 1024);
        var task = CitizenRouteTask.start(point(-2, 64), point(2, 64));
        try (var planning = new CitizenTravelPlanning(queue::add, () -> 0L)) {
            assertTrue(planning.pulse(FIRST, task, TERRITORY, memory, p -> true).waiting());
            Thread.ofVirtual().start(queue.remove()).join();
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void drainsAllWorkersEvenIfBothFail() throws Exception {
        var owner = Thread.currentThread();
        var queue = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(64 * 1024);
        var task = CitizenRouteTask.start(point(-2, 64), point(2, 64));
        var planning = new CitizenTravelPlanning(queue::add, () -> {
            if (Thread.currentThread() != owner) throw new IllegalStateException("worker clock failed");
            return 0L;
        });
        assertTrue(planning.pulse(FIRST, task, TERRITORY, memory, p -> true).waiting());
        assertTrue(planning.pulse(SECOND, task, TERRITORY, memory, p -> true).waiting());
        while (!queue.isEmpty()) Thread.ofVirtual().start(queue.remove()).join();
        var failure = assertThrows(java.util.concurrent.CompletionException.class, planning::close);
        assertEquals(1, failure.getSuppressed().length);
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void shutdownPreservesTheOriginalFailureSharedByTwoWorkers() throws Exception {
        var owner = Thread.currentThread();
        var queue = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(64 * 1024);
        var task = CitizenRouteTask.start(point(-2, 64), point(2, 64));
        var shared = new java.util.concurrent.CompletionException(
                new IllegalStateException("shared worker failure"));
        var planning = new CitizenTravelPlanning(queue::add, () -> {
            if (Thread.currentThread() != owner) throw shared;
            return 0L;
        });
        assertTrue(planning.pulse(FIRST, task, TERRITORY, memory, p -> true).waiting());
        assertTrue(planning.pulse(SECOND, task, TERRITORY, memory, p -> true).waiting());
        assertEquals(2, queue.size());
        while (!queue.isEmpty()) Thread.ofVirtual().start(queue.remove()).join();
        assertSame(shared, assertThrows(java.util.concurrent.CompletionException.class, planning::close));
        assertEquals(0, shared.getSuppressed().length);
        assertEquals(0, memory.reservedBytes());
        assertDoesNotThrow(planning::close);
    }

    private static CitizenTravelPlanning.Pulse await(CitizenTravelPlanning planning, UUID resident,
            CitizenRouteTask task, MemoryBudget memory, Predicate<BlockPoint> standing) {
        return await(planning, resident, task, TERRITORY, memory, standing);
    }

    private static CitizenTravelPlanning.Pulse await(CitizenTravelPlanning planning, UUID resident,
            CitizenRouteTask task, Cuboid territory, MemoryBudget memory, Predicate<BlockPoint> standing) {
        long timeout = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (System.nanoTime() < timeout) {
            var result = planning.pulse(resident, task, territory, memory, standing);
            if (!result.waiting()) return result;
            Thread.yield();
        }
        throw new AssertionError("detached route was never returned");
    }
}
