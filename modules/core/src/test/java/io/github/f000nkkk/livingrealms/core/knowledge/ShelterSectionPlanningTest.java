package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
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
import static org.junit.jupiter.api.Assertions.*;

final class ShelterSectionPlanningTest {
    private static final BlockPoint ORIGIN = new BlockPoint(8, 64, 8);
    private static final Cuboid CUBE = new Cuboid(ORIGIN, new BlockPoint(9, 65, 9));
    private static final Cuboid HALO = new Cuboid(new BlockPoint(6, 63, 6), new BlockPoint(10, 68, 10));
    private static final BlockPoint REFUGE = new BlockPoint(7, 64, 8);
    private static final NamespacedId COBBLE = new NamespacedId("minecraft", "cobblestone");
    private static final NamespacedId STONE = new NamespacedId("livingrealms", "stone");
    private static final UUID ORDER = new UUID(0, 1);

    private static MaterializedShelter model() {
        var plot = new Cuboid(ORIGIN, new BlockPoint(12, 68, 12));
        var shape = ShelterPlan.create(ORIGIN, 5, 5, 3, plot).ok().toOptional().orElseThrow();
        var preference = new MaterializedShelter.Preference(STONE, Set.of());
        return MaterializedShelter.create(shape, preference, preference, preference,
                java.util.List.of(new ConstructionPalette.Candidate(COBBLE, STONE, Set.of(
                        new NamespacedId("livingrealms", "construction/floor"),
                        new NamespacedId("livingrealms", "construction/wall"),
                        new NamespacedId("livingrealms", "construction/roof")), 96, true)))
                .ok().toOptional().orElseThrow();
    }

    private static ShelterSectionPlanning.Scope scope(long revision) {
        return new ShelterSectionPlanning.Scope(ORDER, new Revision(revision), CUBE, HALO, REFUGE);
    }

    private static ShelterBuildSite.Sample terrain(BlockPoint p) {
        return p.y() == 63 ? SOLID_SUPPORT : OPEN;
    }

    @Test
    void samplesInBoundedOwnerPulsesAndWorkerReceivesOnlyDetachedCells() throws InterruptedException {
        var deferred = new AtomicReference<Runnable>();
        var memory = new MemoryBudget(5000);
        var owner = Thread.currentThread();
        var reads = new java.util.HashSet<BlockPoint>();
        var current = scope(0);
        try (var planning = new ShelterSectionPlanning(new SingleFlight<>(deferred::set), () -> 0)) {
            assertEquals(ShelterSectionPlanning.Admission.CAPTURING,
                    planning.begin(model(), current, 1024, memory, id -> {
                        assertSame(owner, Thread.currentThread());
                        return id.equals(COBBLE);
                    }));
            assertEquals(ShelterSectionPlanning.Admission.BUSY,
                    planning.begin(model(), scope(1), 1024, memory, COBBLE::equals));
            ShelterBuildSite.Reader reader = point -> {
                assertSame(owner, Thread.currentThread());
                assertTrue(reads.add(point));
                return terrain(point);
            };
            assertEquals(ShelterSectionPlanning.Pulse.CAPTURING, planning.pulse(current, reader));
            assertEquals(128, reads.size());
            assertEquals(ShelterSectionPlanning.Pulse.WORKING, planning.pulse(current, reader));
            assertEquals(150, reads.size());
            assertEquals(ShelterSectionPlanning.Pulse.WORKING, planning.pulse(current, point -> fail("already detached")));
            assertTrue(planning.poll(current, p -> fail("no outcome to validate")).isNone());
            Thread.startVirtualThread(deferred.get()).join();
            assertTrue(memory.reservedBytes() > 0);
            var rechecked = new java.util.HashSet<BlockPoint>();
            ShelterBuildSite.Reader review = point -> {
                assertSame(owner, Thread.currentThread());
                assertTrue(rechecked.add(point));
                return terrain(point);
            };
            assertTrue(planning.poll(current, review).isNone());
            assertEquals(128, rechecked.size());
            assertEquals(ShelterSectionPlanning.Pulse.VALIDATING, planning.pulse(current, p -> fail("already detached")));
            assertEquals(ShelterSectionPlanning.Admission.BUSY,
                    planning.begin(model(), current, 1024, memory, COBBLE::equals));
            var result = planning.poll(current, review).toOptional().orElseThrow();
            assertEquals(reads, rechecked);
            assertEquals(current, result.scope());
            assertEquals(7, result.plan().ok().toOptional().orElseThrow().order().size());
            assertTrue(planning.poll(current, p -> fail("no outcome to validate")).isNone());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void staleSnapshotOrAnswerCannotBeRevivedAndLeasesAreRetired() throws InterruptedException {
        var deferred = new AtomicReference<Runnable>();
        var clock = new AtomicLong();
        var memory = new MemoryBudget(5000);
        var before = scope(0);
        var now = scope(1);
        try (var planning = new ShelterSectionPlanning(new SingleFlight<>(deferred::set), clock::get)) {
            assertEquals(ShelterSectionPlanning.Pulse.IDLE, planning.pulse(before, p -> fail("not capturing")));
            assertEquals(ShelterSectionPlanning.Admission.CAPTURING,
                    planning.begin(model(), before, 1024, memory, COBBLE::equals));
            int[] reads = {0};
            assertEquals(ShelterSectionPlanning.Pulse.CAPTURING, planning.pulse(before, p -> {
                reads[0]++;
                clock.addAndGet(300_000);
                return terrain(p);
            }));
            assertEquals(4, reads[0]);
            assertEquals(ShelterSectionPlanning.Pulse.STALE, planning.pulse(now, p -> fail("revoked snapshot")));
            assertEquals(0, memory.reservedBytes());
            assertEquals(ShelterSectionPlanning.Admission.CAPTURING,
                    planning.begin(model(), before, 1024, memory, COBBLE::equals));
            assertEquals(ShelterSectionPlanning.Pulse.CAPTURING, planning.pulse(before, ShelterSectionPlanningTest::terrain));
            assertEquals(ShelterSectionPlanning.Pulse.WORKING, planning.pulse(before, ShelterSectionPlanningTest::terrain));
            assertTrue(planning.poll(now, p -> fail("stale revision")).isNone()); // Invalidate while the worker is still outstanding.
            assertEquals(ShelterSectionPlanning.Pulse.STALE, planning.pulse(before, p -> fail("revoked answer")));
            Thread.startVirtualThread(deferred.get()).join();
            assertTrue(planning.poll(before, p -> fail("stale revision")).isNone());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void rejectsLostFootingAndBlockedHeadroomEvenWhenTheScopeWasNotAdvanced() throws InterruptedException {
        var current = scope(0);
        var memory = new MemoryBudget(5000);
        var deferred = new AtomicReference<Runnable>();
        try (var planning = new ShelterSectionPlanning(new SingleFlight<>(deferred::set), () -> 0)) {
            for (var changed : java.util.List.of(new BlockPoint(7, 63, 8), new BlockPoint(7, 65, 8))) {
                assertEquals(ShelterSectionPlanning.Admission.CAPTURING,
                        planning.begin(model(), current, 1024, memory, COBBLE::equals));
                planning.pulse(current, ShelterSectionPlanningTest::terrain);
                planning.pulse(current, ShelterSectionPlanningTest::terrain);
                Thread.startVirtualThread(deferred.get()).join();
                assertTrue(planning.poll(current, point -> point.equals(changed)
                        ? ShelterBuildSite.Sample.UNKNOWN : terrain(point)).isNone());
                assertEquals(ShelterSectionPlanning.Pulse.IDLE, planning.pulse(current, p -> fail("retired proof")));
                assertEquals(0, memory.reservedBytes());
            }
        }
    }

    @Test
    void watchesScopeAcrossVerificationPulsesAndRetiresWithoutDoingAnyMoreReads() throws InterruptedException {
        var current = scope(0);
        var memory = new MemoryBudget(5000);
        var deferred = new AtomicReference<Runnable>();
        try (var planning = new ShelterSectionPlanning(new SingleFlight<>(deferred::set), () -> 0)) {
            planning.begin(model(), current, 1024, memory, COBBLE::equals);
            planning.pulse(current, ShelterSectionPlanningTest::terrain);
            planning.pulse(current, ShelterSectionPlanningTest::terrain);
            Thread.startVirtualThread(deferred.get()).join();
            assertTrue(planning.poll(current, ShelterSectionPlanningTest::terrain).isNone());
            assertEquals(ShelterSectionPlanning.Pulse.STALE, planning.pulse(scope(1), p -> fail("stale proof")));
            assertEquals(0, memory.reservedBytes());
            assertTrue(planning.poll(current, p -> fail("the old revision cannot revive it")).isNone());
        }
    }

    @Test
    void returnsDetachedRefusalsWithoutReReadingAndDrainsItsLease() throws InterruptedException {
        var current = scope(0);
        var memory = new MemoryBudget(5000);
        var deferred = new AtomicReference<Runnable>();
        try (var planning = new ShelterSectionPlanning(new SingleFlight<>(deferred::set), () -> 0)) {
            planning.begin(model(), current, 1024, memory, COBBLE::equals);
            planning.pulse(current, p -> OPEN);
            planning.pulse(current, p -> OPEN);
            Thread.startVirtualThread(deferred.get()).join();
            var out = planning.poll(current, p -> fail("no successful route to validate")).toOptional().orElseThrow();
            assertTrue(out.plan().isErrAnd(ShelterBuildPlan.Failure.INVALID_INPUT::equals));
            assertEquals(0, memory.reservedBytes());
        }
    }

    @Test
    void shutdownIsTerminalAndThePublicPlannerReleasesAnUnsubmittedSnapshot() {
        var budget = new MemoryBudget(5000);
        var current = scope(0);
        var planning = new ShelterSectionPlanning();
        assertEquals(ShelterSectionPlanning.Admission.CAPTURING,
                planning.begin(model(), current, 1024, budget, COBBLE::equals));
        assertTrue(budget.reservedBytes() > 0);
        planning.close();
        assertEquals(0, budget.reservedBytes());
        assertEquals(ShelterSectionPlanning.Admission.INVALID,
                planning.begin(model(), current, 1024, budget, id -> fail("closed planner")));
        planning.close();
    }

    @Test
    void rejectedAdmissionAndSubmissionLeaveMemoryAndTheNextRequestIntact() {
        var rejected = new SingleFlight<ShelterSectionPlanning.Outcome>(work -> { throw new RejectedExecutionException(); });
        var memory = new MemoryBudget(5000);
        var current = scope(0);
        try (var planning = new ShelterSectionPlanning(rejected, () -> 0)) {
            assertEquals(ShelterSectionPlanning.Admission.INVALID, planning.begin(model(), current, 0, memory, COBBLE::equals));
            assertEquals(ShelterSectionPlanning.Admission.INVALID, planning.begin(model(), current, 1024, memory, id -> false));
            assertEquals(ShelterSectionPlanning.Admission.MEMORY_REFUSED,
                    planning.begin(model(), current, 1024, new MemoryBudget(0), COBBLE::equals));
            assertEquals(ShelterSectionPlanning.Admission.CAPTURING,
                    planning.begin(model(), current, 1024, memory, COBBLE::equals));
            assertEquals(ShelterSectionPlanning.Pulse.CAPTURING, planning.pulse(current, ShelterSectionPlanningTest::terrain));
            assertThrows(RejectedExecutionException.class, () -> planning.pulse(current, ShelterSectionPlanningTest::terrain));
            assertEquals(0, memory.reservedBytes());
            assertEquals(ShelterSectionPlanning.Admission.CAPTURING,
                    planning.begin(model(), current, 1024, memory, COBBLE::equals));
        }
        assertEquals(0, memory.reservedBytes());
    }
}
