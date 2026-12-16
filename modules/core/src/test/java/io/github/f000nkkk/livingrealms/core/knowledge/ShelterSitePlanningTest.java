package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.async.SingleFlight;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite.Sample.OPEN;
import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite.Sample.SOLID_SUPPORT;
import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite.Sample.UNKNOWN;
import static org.junit.jupiter.api.Assertions.*;

final class ShelterSitePlanningTest {
    private static final BlockPoint ORIGIN = new BlockPoint(8, 64, 8);
    private static final Cuboid PLOT = new Cuboid(ORIGIN, new BlockPoint(12, 68, 12));
    private static final Cuboid SITE = new Cuboid(new BlockPoint(6, 62, 6), new BlockPoint(14, 70, 14));
    private static final NamespacedId COBBLE = new NamespacedId("minecraft", "cobblestone");
    private static final NamespacedId STONE = new NamespacedId("livingrealms", "stone");
    private static final int CUBE_CELLS = 9 * 9 * 9;

    private static MaterializedShelter model() {
        var shape = ShelterPlan.create(ORIGIN, 5, 5, 3, PLOT).ok().toOptional().orElseThrow();
        var preference = new MaterializedShelter.Preference(STONE, Set.of());
        return MaterializedShelter.create(shape, preference, preference, preference,
                List.of(new ConstructionPalette.Candidate(COBBLE, STONE, Set.of(
                        new NamespacedId("livingrealms", "construction/floor"),
                        new NamespacedId("livingrealms", "construction/wall"),
                        new NamespacedId("livingrealms", "construction/roof")), 96, true)))
                .ok().toOptional().orElseThrow();
    }

    private static ShelterSitePlanning.Scope scope(int revision, int refugeHeight) {
        return new ShelterSitePlanning.Scope(new UUID(0, 1), new Revision(revision), SITE,
                new BlockPoint(7, refugeHeight, 10));
    }

    private static void finishCapture(ShelterSitePlanning planning, ShelterSitePlanning.Scope scope,
            ShelterBuildSite.Reader read) {
        for (int i = 0; i < 5; i++) assertEquals(ShelterSitePlanning.Pulse.CAPTURING, planning.pulse(scope, read));
        assertEquals(ShelterSitePlanning.Pulse.WORKING, planning.pulse(scope, read));
    }

    private static ShelterBuildSite.Sample flat(BlockPoint point) {
        return point.y() <= 63 ? SOLID_SUPPORT : OPEN;
    }

    private static ShelterBuildSite.Sample terrace(BlockPoint point) {
        return point.y() <= 63 || (point.y() == 64 && !PLOT.contains(point)) ? SOLID_SUPPORT : OPEN;
    }

    @Test
    void workerUsesOnlyCanonicalBytesAndExistingCompleteFlatOrScaffoldSchedules() throws InterruptedException {
        var owner = Thread.currentThread();
        var memory = new MemoryBudget(512_000);
        var task = new AtomicReference<Runnable>();
        var model = model();
        for (boolean needsScaffold : new boolean[]{false, true}) {
            var scope = scope(0, needsScaffold ? 64 : 65);
            ShelterBuildSite.Reader terrain = needsScaffold ? ShelterSitePlanningTest::flat : ShelterSitePlanningTest::terrace;
            var expected = (needsScaffold
                    ? ShelterBuildSite.planWithScaffolding(model, SITE, scope.refuge(), 512, memory, COBBLE::equals, terrain, 4)
                    : ShelterBuildSite.planWithSupports(model, SITE, scope.refuge(), 512, memory, COBBLE::equals, terrain, List.of(), 0))
                    .ok().toOptional().orElseThrow();
            var acquired = new ArrayList<BlockPoint>();
            var rechecked = new ArrayList<BlockPoint>();
            try (var planning = new ShelterSitePlanning(new SingleFlight<>(task::set), () -> 0)) {
                assertEquals(ShelterSitePlanning.Admission.CAPTURING, planning.begin(model, scope, 512, memory,
                        id -> { assertSame(owner, Thread.currentThread()); return COBBLE.equals(id); }, 4));
                assertEquals(ShelterSitePlanning.Admission.BUSY, planning.begin(model, scope, 512, memory, COBBLE::equals, 4));
                finishCapture(planning, scope, point -> {
                    assertSame(owner, Thread.currentThread());
                    acquired.add(point);
                    return terrain.read(point);
                });
                assertEquals(CUBE_CELLS, acquired.size());
                assertEquals(CUBE_CELLS, Set.copyOf(acquired).size());
                assertEquals(SITE.min(), acquired.getFirst());
                assertEquals(SITE.max(), acquired.getLast());
                assertEquals(new BlockPoint(7, 62, 6), acquired.get(1));
                assertEquals(new BlockPoint(6, 62, 7), acquired.get(9));
                assertEquals(new BlockPoint(6, 63, 6), acquired.get(81));
                assertTrue(planning.poll(scope, point -> fail("no worker result yet")).isNone());
                Thread.startVirtualThread(task.get()).join();
                assertTrue(memory.reservedBytes() > 0);
                ShelterBuildSite.Reader recheck = point -> {
                    assertSame(owner, Thread.currentThread());
                    rechecked.add(point);
                    return terrain.read(point);
                };
                for (int i = 1; i <= 5; i++) {
                    assertTrue(planning.poll(scope, recheck).isNone());
                    assertEquals(128 * i, rechecked.size());
                    assertEquals(ShelterSitePlanning.Pulse.VALIDATING, planning.pulse(scope, p -> fail("already detached")));
                }
                var answer = planning.poll(scope, recheck).toOptional().orElseThrow();
                assertEquals(scope, answer.scope());
                assertEquals(expected, answer.plan().ok().toOptional().orElseThrow());
                assertEquals(acquired, rechecked);
                assertEquals(96, expected.permanent().size());
                assertEquals(needsScaffold ? 4 : 0, expected.install().size());
                assertTrue(planning.poll(scope, p -> fail("one delivery only")).isNone());
            }
            assertEquals(0, memory.reservedBytes());
        }
    }

    @Test
    void unknownCaptureAndLateGeometryRefusalCannotIssueAPlan() throws InterruptedException {
        var scope = scope(0, 65);
        var budget = new MemoryBudget(512_000);
        var task = new AtomicReference<Runnable>();
        try (var planning = new ShelterSitePlanning(new SingleFlight<>(task::set), () -> 0)) {
            assertEquals(ShelterSitePlanning.Admission.CAPTURING, planning.begin(model(), scope, 512, budget, COBBLE::equals, 0));
            assertEquals(ShelterSitePlanning.Pulse.UNKNOWN, planning.pulse(scope, point -> UNKNOWN));
            assertNull(task.get());
            assertEquals(0, budget.reservedBytes());
            assertEquals(ShelterSitePlanning.Admission.CAPTURING, planning.begin(model(), scope, 512, budget, COBBLE::equals, 0));
            finishCapture(planning, scope, ShelterSitePlanningTest::terrace);
            Thread.startVirtualThread(task.get()).join();
            assertTrue(planning.poll(scope, point -> point.equals(SITE.min()) ? OPEN : terrace(point)).isNone());
            assertEquals(ShelterSitePlanning.Pulse.IDLE, planning.pulse(scope, point -> fail("stale surface")));
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void staleIdentityOrCancellationRetiresAWorkerWithoutReplayingOldRequest() throws InterruptedException {
        var scope = scope(0, 65);
        var edited = scope(1, 65);
        var budget = new MemoryBudget(512_000);
        var task = new AtomicReference<Runnable>();
        try (var planning = new ShelterSitePlanning(new SingleFlight<>(task::set), () -> 0)) {
            planning.begin(model(), scope, 512, budget, COBBLE::equals, 0);
            assertEquals(ShelterSitePlanning.Pulse.STALE, planning.pulse(edited, p -> fail("old owner scope")));
            assertEquals(0, budget.reservedBytes());
            planning.begin(model(), scope, 512, budget, COBBLE::equals, 0);
            finishCapture(planning, scope, ShelterSitePlanningTest::terrace);
            assertTrue(planning.poll(edited, p -> fail("stale while running")).isNone());
            assertTrue(budget.reservedBytes() > 0);
            assertEquals(ShelterSitePlanning.Pulse.STALE, planning.pulse(scope, p -> fail("old does not revive")));
            Thread.startVirtualThread(task.get()).join();
            assertTrue(planning.poll(scope, p -> fail("cancelled result")).isNone());
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void timedWorkerAndAdmissionFailuresLeaveMemoryAndOwnerIntact() throws InterruptedException {
        var scope = scope(0, 65);
        var budget = new MemoryBudget(512_000);
        var task = new AtomicReference<Runnable>();
        var owner = Thread.currentThread();
        var workerTime = new AtomicLong();
        try (var planning = new ShelterSitePlanning(new SingleFlight<>(task::set),
                () -> Thread.currentThread() == owner ? 0 : workerTime.getAndAdd(TimeUnit.SECONDS.toNanos(1)))) {
            var model = model();
            var offOwner = new AtomicReference<Throwable>();
            Thread.startVirtualThread(() -> {
                try { planning.begin(model, scope, 512, budget, COBBLE::equals, 4); }
                catch (RuntimeException failure) { offOwner.set(failure); }
            }).join();
            assertInstanceOf(IllegalStateException.class, offOwner.get());
            assertEquals(ShelterSitePlanning.Admission.INVALID, planning.begin(model, scope, 0, budget, COBBLE::equals, 4));
            assertEquals(ShelterSitePlanning.Admission.INVALID, planning.begin(model, scope, 512, budget, id -> false, 4));
            assertEquals(ShelterSitePlanning.Admission.MEMORY_REFUSED,
                    planning.begin(model, scope, 512, new MemoryBudget(4096), COBBLE::equals, 4));
            assertEquals(ShelterSitePlanning.Admission.CAPTURING, planning.begin(model, scope, 512, budget, COBBLE::equals, 4));
            finishCapture(planning, scope, ShelterSitePlanningTest::terrace);
            Thread.startVirtualThread(task.get()).join();
            var result = planning.poll(scope, point -> fail("timed-out route cannot be reviewed")).toOptional().orElseThrow();
            assertTrue(result.plan().isErrAnd(ShelterBuildPlan.Failure.SEARCH_LIMIT::equals));
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void reentrantObservationsCannotRetireOrReplaceTheCurrentSnapshot() throws InterruptedException {
        var scope = scope(0, 65);
        var budget = new MemoryBudget(512_000);
        var task = new AtomicReference<Runnable>();
        var model = model();
        try (var planning = new ShelterSitePlanning(new SingleFlight<>(task::set), () -> 0)) {
            assertEquals(ShelterSitePlanning.Admission.CAPTURING, planning.begin(model, scope, 512, budget, id -> {
                assertNestedOperationsRejected(planning, model, scope, budget);
                assertEquals(0, budget.reservedBytes());
                return COBBLE.equals(id);
            }, 0));
            long retained = budget.reservedBytes();
            assertTrue(retained > 0);
            var firstCapture = new AtomicBoolean(true);
            finishCapture(planning, scope, point -> {
                if (firstCapture.getAndSet(false)) {
                    assertNestedOperationsRejected(planning, model, scope, budget);
                    assertEquals(retained, budget.reservedBytes());
                    assertNull(task.get());
                }
                return terrace(point);
            });
            Thread.startVirtualThread(task.get()).join();
            assertFalse(firstCapture.get());
            var firstReview = new AtomicBoolean(true);
            ShelterBuildSite.Reader reviewer = point -> {
                if (firstReview.getAndSet(false)) {
                    assertNestedOperationsRejected(planning, model, scope, budget);
                    assertEquals(retained, budget.reservedBytes());
                }
                return terrace(point);
            };
            for (int i = 0; i < 5; i++) {
                assertTrue(planning.poll(scope, reviewer).isNone());
            }
            var answer = planning.poll(scope, reviewer).toOptional().orElseThrow();
            assertTrue(answer.plan().isOk());
            assertEquals(scope, answer.scope());
            assertFalse(firstReview.get());
            assertEquals(0, budget.reservedBytes());
            assertEquals(ShelterSitePlanning.Pulse.IDLE, planning.pulse(scope, p -> fail("retired")));
        }
    }

    private static void assertNestedOperationsRejected(ShelterSitePlanning planning, MaterializedShelter model,
            ShelterSitePlanning.Scope scope, MemoryBudget budget) {
        assertThrows(IllegalStateException.class, planning::invalidate);
        assertThrows(IllegalStateException.class, planning::close);
        assertThrows(IllegalStateException.class, () -> planning.begin(model, scope, 512, budget,
                id -> fail("nested material observation"), 0));
        assertThrows(IllegalStateException.class, () -> planning.pulse(scope, p -> fail("nested capture")));
        assertThrows(IllegalStateException.class, () -> planning.poll(scope, p -> fail("nested review")));
    }

    @Test
    void captureAndReviewCallbackFailureReleaseTheSnapshotAndAllowFreshWork() throws InterruptedException {
        var scope = scope(0, 65);
        var budget = new MemoryBudget(512_000);
        var task = new AtomicReference<Runnable>();
        var model = model();
        var failure = new IllegalStateException("terrain observation failed");
        try (var planning = new ShelterSitePlanning(new SingleFlight<>(task::set), () -> 0)) {
            assertSame(failure, assertThrows(IllegalStateException.class, () ->
                    planning.begin(model, scope, 512, budget, id -> { throw failure; }, 0)));
            assertEquals(0, budget.reservedBytes());
            assertEquals(ShelterSitePlanning.Admission.CAPTURING,
                    planning.begin(model, scope, 512, budget, COBBLE::equals, 0));
            assertSame(failure, assertThrows(IllegalStateException.class,
                    () -> planning.pulse(scope, point -> { throw failure; })));
            assertNull(task.get());
            assertEquals(0, budget.reservedBytes());
            assertEquals(ShelterSitePlanning.Admission.CAPTURING,
                    planning.begin(model, scope, 512, budget, COBBLE::equals, 0));
            finishCapture(planning, scope, ShelterSitePlanningTest::terrace);
            Thread.startVirtualThread(task.get()).join();
            assertSame(failure, assertThrows(IllegalStateException.class,
                    () -> planning.poll(scope, point -> { throw failure; })));
            assertEquals(0, budget.reservedBytes());
            assertEquals(ShelterSitePlanning.Pulse.IDLE, planning.pulse(scope, p -> fail("failed review retired")));
            assertEquals(ShelterSitePlanning.Admission.CAPTURING,
                    planning.begin(model, scope, 512, budget, COBBLE::equals, 0));
            planning.invalidate();
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void rejectedWorkerSubmissionDoesNotPinTheSiteAndClosedPlannerStaysClosed() throws InterruptedException {
        var scope = scope(0, 65);
        var budget = new MemoryBudget(512_000);
        var task = new AtomicReference<Runnable>();
        var reject = new AtomicBoolean(true);
        var refused = new RejectedExecutionException("injected rejection");
        var model = model();
        var planning = new ShelterSitePlanning(new SingleFlight<>(work -> {
            if (reject.getAndSet(false)) {
                throw refused;
            }
            task.set(work);
        }), () -> 0);
        try (planning) {
            assertEquals(ShelterSitePlanning.Admission.CAPTURING,
                    planning.begin(model, scope, 512, budget, COBBLE::equals, 0));
            for (int i = 0; i < 5; i++) {
                assertEquals(ShelterSitePlanning.Pulse.CAPTURING,
                        planning.pulse(scope, ShelterSitePlanningTest::terrace));
            }
            assertSame(refused, assertThrows(RejectedExecutionException.class,
                    () -> planning.pulse(scope, ShelterSitePlanningTest::terrace)));
            assertEquals(0, budget.reservedBytes());
            assertNull(task.get());
            assertEquals(ShelterSitePlanning.Admission.CAPTURING,
                    planning.begin(model, scope, 512, budget, COBBLE::equals, 0));
            finishCapture(planning, scope, ShelterSitePlanningTest::terrace);
            Thread.startVirtualThread(task.get()).join();
            assertTrue(planning.poll(scope, ShelterSitePlanningTest::terrace).isNone());
            assertTrue(budget.reservedBytes() > 0);
            planning.invalidate();
            assertEquals(0, budget.reservedBytes());
        }
        assertEquals(ShelterSitePlanning.Admission.INVALID,
                planning.begin(model, scope, 512, budget, id -> fail("closed"), 0));
        assertEquals(ShelterSitePlanning.Pulse.IDLE, planning.pulse(scope, p -> fail("closed")));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void reviewScopeChangeReleasesObservedWorkerBeforeReturningToIdle() throws InterruptedException {
        var scope = scope(0, 65);
        var edited = scope(1, 65);
        var budget = new MemoryBudget(512_000);
        var task = new AtomicReference<Runnable>();
        var model = model();
        try (var planning = new ShelterSitePlanning(new SingleFlight<>(task::set), () -> 0)) {
            for (boolean changeDuringPoll : new boolean[]{false, true}) {
                assertEquals(ShelterSitePlanning.Admission.CAPTURING,
                        planning.begin(model, scope, 512, budget, COBBLE::equals, 0));
                finishCapture(planning, scope, ShelterSitePlanningTest::terrace);
                Thread.startVirtualThread(task.get()).join();
                assertTrue(planning.poll(scope, ShelterSitePlanningTest::terrace).isNone());
                assertTrue(budget.reservedBytes() > 0);
                if (changeDuringPoll) {
                    assertTrue(planning.poll(edited, p -> fail("no old cells after revision change")).isNone());
                } else {
                    assertEquals(ShelterSitePlanning.Pulse.STALE,
                            planning.pulse(edited, p -> fail("no old capture after revision change")));
                }
                assertEquals(0, budget.reservedBytes());
                assertEquals(ShelterSitePlanning.Pulse.IDLE, planning.pulse(scope, p -> fail("old review retired")));
            }
        }
    }

    @Test
    void ownerCaptureAndReviewYieldAtTheTimeBoundaryWithoutLosingTheirPlace() throws InterruptedException {
        var scope = scope(0, 65);
        var budget = new MemoryBudget(512_000);
        var task = new AtomicReference<Runnable>();
        var clock = new AtomicLong();
        var step = new AtomicLong();
        try (var planning = new ShelterSitePlanning(new SingleFlight<>(task::set),
                () -> clock.getAndAdd(step.get()))) {
            assertEquals(ShelterSitePlanning.Admission.CAPTURING,
                    planning.begin(model(), scope, 512, budget, COBBLE::equals, 0));
            step.set(TimeUnit.MILLISECONDS.toNanos(1));
            assertEquals(ShelterSitePlanning.Pulse.CAPTURING,
                    planning.pulse(scope, p -> fail("capture time slice exhausted")));
            assertNull(task.get());
            step.set(0);
            finishCapture(planning, scope, ShelterSitePlanningTest::terrace);
            Thread.startVirtualThread(task.get()).join();
            step.set(TimeUnit.MILLISECONDS.toNanos(1));
            assertTrue(planning.poll(scope, p -> fail("review time slice exhausted")).isNone());
            assertTrue(budget.reservedBytes() > 0);
            step.set(0);
            for (int i = 0; i < 5; i++) {
                assertTrue(planning.poll(scope, ShelterSitePlanningTest::terrace).isNone());
            }
            assertTrue(planning.poll(scope, ShelterSitePlanningTest::terrace)
                    .toOptional().orElseThrow().plan().isOk());
            assertEquals(0, budget.reservedBytes());
        }
    }
}
