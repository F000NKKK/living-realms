package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenPathSearchTest {

    private static final BlockPoint START = new BlockPoint(0, 64, 0);
    private static final Cuboid TERRITORY = new Cuboid(new BlockPoint(-20, 0, -20), new BlockPoint(20, 100, 20));

    private static MemoryBudget memory() {
        return new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES);
    }

    @Test
    void familyPreferenceUsesOneSearchAndFallsBackToReachableOrdinaryGoal() {
        var near = new BlockPoint(1, 64, 0);
        var family = new BlockPoint(3, 64, 0);
        var far = new BlockPoint(4, 64, 0);
        var memory = memory();
        CitizenPathSearch.Reader level = (from, to) -> from.y() == to.y()
                ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
        assertEquals(family, CitizenPathSearch.findPreferred(TERRITORY, START, Set.of(near, family),
                Set.of(family), memory, level).ok().toOptional().orElseThrow().goal());
        assertEquals(near, CitizenPathSearch.findPreferred(TERRITORY, START, Set.of(near, far),
                Set.of(far), memory, level).ok().toOptional().orElseThrow().goal());
        assertEquals(near, CitizenPathSearch.findPreferred(TERRITORY, START, Set.of(near, family),
                Set.of(family), memory, (from, to) -> to.equals(family) ? CitizenPathSearch.Edge.UNAVAILABLE
                        : level.read(from, to)).ok().toOptional().orElseThrow().goal());
        assertEquals(near, CitizenPathSearch.findPreferred(TERRITORY, START, Set.of(near),
                Set.of(family), memory, level).ok().toOptional().orElseThrow().goal());
        assertEquals(START, CitizenPathSearch.findPreferred(TERRITORY, START, Set.of(START, family),
                Set.of(family), memory, level).ok().toOptional().orElseThrow().goal());
        assertEquals(START, CitizenPathSearch.findPreferred(TERRITORY, START, Set.of(START, family),
                Set.of(START), memory, level).ok().toOptional().orElseThrow().goal());
        assertEquals(CitizenPathSearch.Failure.OUTSIDE_WINDOW, CitizenPathSearch.findPreferred(TERRITORY, START,
                Set.of(), Set.of(family), memory, level).err().toOptional().orElseThrow());
        assertEquals(CitizenPathSearch.Failure.MEMORY_REFUSED, CitizenPathSearch.findPreferred(TERRITORY, START,
                Set.of(near, family), Set.of(family), new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES - 1), level)
                .err().toOptional().orElseThrow());
        assertEquals(near, CitizenPathSearch.findPreferred(TERRITORY, START, Set.of(near, family),
                Set.of(family), memory, (from, to) -> to.equals(near) || to.equals(START)
                        ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED)
                .ok().toOptional().orElseThrow().goal());
        assertEquals(CitizenPathSearch.Failure.NO_PATH, CitizenPathSearch.findPreferred(TERRITORY, START,
                Set.of(near, family), Set.of(family), memory, (from, to) -> CitizenPathSearch.Edge.BLOCKED)
                .err().toOptional().orElseThrow());
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void detachedSnapshotOnlyTouchesTerrainOnOwnerAndSolvesOnAnotherThread() throws Exception {
        var territory = new Cuboid(new BlockPoint(0, 62, 0), new BlockPoint(24, 67, 20));
        var origin = new BlockPoint(2, 64, 5);
        var refuge = new BlockPoint(15, 64, 5);
        var budget = new MemoryBudget(512_000);
        var owner = Thread.currentThread();
        var result = new java.util.concurrent.CompletableFuture<java.util.List<BlockPoint>>();
        try (var snapshot = ConstructionRetreatSnapshot.start(territory, origin, refuge, 96, budget)
                .toOptional().orElseThrow()) {
            while (!snapshot.capture(cell -> {
                assertSame(owner, Thread.currentThread());
                return cell.x() != 7 || cell.z() >= 11;
            })) {
                assertFalse(snapshot.expired());
            }
            var thread = Thread.ofVirtual().start(() -> {
                assertNotSame(owner, Thread.currentThread());
                result.complete(snapshot.solve());
            });
            thread.join();
            var path = result.get(1, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(26, path.size());
            assertEquals(origin, path.getFirst());
            assertEquals(refuge, path.getLast());
            snapshot.cancel();
            assertTrue(snapshot.solve().isEmpty());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void detachedRetreatPrunesImpossibleCellsAndTakesAFullLengthDetourPastOldRadius() {
        var territory = new Cuboid(new BlockPoint(0, 62, 0), new BlockPoint(80, 68, 80));
        var origin = new BlockPoint(0, 64, 0);
        var refuge = new BlockPoint(26, 64, 0);
        var budget = new MemoryBudget(512_000);
        try (var snapshot = ConstructionRetreatSnapshot.start(territory, origin, refuge, 96, budget, () -> 0)
                .toOptional().orElseThrow()) {
            assertEquals(29, snapshot.area().max().x());
            assertEquals(3, snapshot.area().max().z());
            var reads = new AtomicInteger();
            while (!snapshot.capture(point -> {
                reads.incrementAndGet();
                return point.x() != 13 || point.z() == 3;
            })) {}
            assertEquals(114, reads.get()); // 120 rectangle cells, minus six unreachable corners.
            var path = snapshot.solve();
            assertEquals(33, path.size());
            assertEquals(origin, path.getFirst());
            assertEquals(refuge, path.getLast());
            assertTrue(path.contains(new BlockPoint(13, 64, 3)));
        }
        try (var snapshot = ConstructionRetreatSnapshot.start(territory, origin, refuge, 192, budget, () -> 0)
                .toOptional().orElseThrow()) {
            while (!snapshot.capture(point -> point.x() != 13)) {}
            assertTrue(snapshot.solve().isEmpty());
        }
        assertTrue(ConstructionRetreatSnapshot.start(territory, origin, new BlockPoint(33, 64, 0),
                192, budget).isNone());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void detachedRetreatReturnsTheDiscoveredShortestPathBeforeTheDeadline() {
        var territory = new Cuboid(new BlockPoint(0, 62, 0), new BlockPoint(32, 68, 32));
        var origin = new BlockPoint(0, 64, 0);
        var refuge = new BlockPoint(8, 64, 0);
        var budget = new MemoryBudget(512_000);
        var time = new java.util.concurrent.atomic.AtomicLong();
        var solving = new java.util.concurrent.atomic.AtomicBoolean();
        try (var snapshot = ConstructionRetreatSnapshot.start(territory, origin, refuge, 96, budget,
                () -> solving.get() ? time.getAndIncrement() : 0L).toOptional().orElseThrow()) {
            while (!snapshot.capture(ignored -> true)) {}
            // Leave enough time to discover the refuge, not to scan all other
            // cells in the same layer and later dequeue the known refuge.
            time.set(5_000_000_000L - 34);
            solving.set(true);
            var expected = java.util.stream.IntStream.rangeClosed(0, 8)
                    .mapToObj(x -> new BlockPoint(x, 64, 0)).toList();
            assertEquals(expected, snapshot.solve());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void detachedRetreatDeadlineGrowsWithApprovedVolumeButStillHasACeiling() {
        var budget = new MemoryBudget(512_000);
        var refuge = new BlockPoint(1, 64, 0);
        assertTrue(ConstructionRetreatSnapshot.start(TERRITORY, START, refuge, 0, budget).isNone());
        for (int[] policy : new int[][] {{96, 5}, {97, 6}, {192, 6}, {193, 7}, {Integer.MAX_VALUE, 15}}) {
            var clock = new java.util.concurrent.atomic.AtomicLong();
            try (var snapshot = ConstructionRetreatSnapshot.start(TERRITORY, START, refuge, policy[0], budget,
                    clock::get).toOptional().orElseThrow()) {
                long deadline = policy[1] * 1_000_000_000L;
                clock.set(deadline - 1);
                assertFalse(snapshot.expired());
                clock.set(deadline);
                assertTrue(snapshot.expired());
                assertFalse(snapshot.capture(point -> { fail("Expired snapshot read terrain"); return false; }));
                assertTrue(snapshot.solve().isEmpty());
            }
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void detachedCaptureYieldsAtTheTimeOrCellLimitBeforeSearching() {
        var budget = new MemoryBudget(512_000);
        var clock = new java.util.concurrent.atomic.AtomicLong();
        var reads = new AtomicInteger();
        try (var snapshot = ConstructionRetreatSnapshot.start(TERRITORY, START, START, 96, budget,
                clock::get).toOptional().orElseThrow()) {
            assertFalse(snapshot.capture(point -> {
                reads.incrementAndGet();
                clock.addAndGet(300_000);
                return true;
            }));
            assertTrue(reads.get() <= 4);
            assertTrue(snapshot.solve().isEmpty());
            int examined = reads.get();
            assertFalse(snapshot.capture(point -> { reads.incrementAndGet(); return true; }));
            assertTrue(reads.get() - examined <= 128);
            while (!snapshot.capture(point -> true)) {}
            assertEquals(java.util.List.of(START), snapshot.solve());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void constructionWalkFindsAStanceBeyondTheOrdinaryWindowWithoutUsingShafts() {
        var goal = new BlockPoint(START.x() + 5, START.y(), START.z());
        var territory = new Cuboid(new BlockPoint(START.x() - 8, START.y() - 1, START.z() - 8),
                new BlockPoint(START.x() + 8, START.y() + 2, START.z() + 8));
        var memory = new MemoryBudget(CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES);
        CitizenPathSearch.Reader level = (from, to) -> from.y() == to.y()
                ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
        assertTrue(CitizenPathSearch.findAny(territory, START, Set.of(goal), memory, level)
                .isErrAnd(CitizenPathSearch.Failure.OUTSIDE_WINDOW::equals));
        var approach = CitizenPathSearch.findAnyConstructionWalk(territory, START, Set.of(goal), memory, level)
                .ok().toOptional().orElseThrow();
        assertEquals(goal, approach.goal());
        assertEquals(5, approach.route().distance());
        assertEquals(5, CitizenPathSearch.findConstructionWalk(territory, goal, START, memory, level)
                .ok().toOptional().orElseThrow().distance());
    }

    @Test
    void constructionChecksEveryRungOnATallShaftWithoutScanningTheTerrain() {
        var top = new BlockPoint(START.x(), START.y() + 10, START.z());
        var budget = new MemoryBudget(0);
        var reads = new AtomicInteger();
        CitizenPathSearch.Reader noWalking = (from, to) -> fail("shaft does not inspect horizontal detours");
        CitizenPathSearch.Reader shaft = (from, to) -> {
            assertEquals(from.x(), to.x());
            assertEquals(from.z(), to.z());
            assertEquals(1, Math.abs(to.y() - from.y()));
            reads.incrementAndGet();
            return CitizenPathSearch.Edge.PASSABLE;
        };
        var firstUp = new BlockPoint(START.x(), START.y() + 1, START.z());
        var firstDown = new BlockPoint(top.x(), top.y() - 1, top.z());
        assertEquals(new CitizenPathSearch.Route(firstUp, 10),
                CitizenPathSearch.findConstruction(TERRITORY, START, top, budget, noWalking, shaft)
                        .ok().toOptional().orElseThrow());
        assertEquals(10, reads.getAndSet(0));
        assertEquals(new CitizenPathSearch.Route(firstDown, 10),
                CitizenPathSearch.findConstruction(TERRITORY, top, START, budget, noWalking, shaft)
                        .ok().toOptional().orElseThrow());
        assertEquals(10, reads.get());
        assertEquals(0, budget.reservedBytes());
        assertTrue(CitizenPathSearch.findWithScaffolding(TERRITORY, START, top, budget, noWalking,
                (from, to) -> fail("normal walks retain the small window"))
                .isErrAnd(CitizenPathSearch.Failure.OUTSIDE_WINDOW::equals));
    }

    @Test
    void missingOrUnloadedRungDoesNotTurnATallShaftIntoAWalkableRoute() {
        var top = new BlockPoint(START.x(), START.y() + 10, START.z());
        var broken = new BlockPoint(START.x(), START.y() + 5, START.z());
        var budget = new MemoryBudget(0);
        CitizenPathSearch.Reader noWalking = (from, to) -> fail("this only checks same-column rungs");
        for (var edge : new CitizenPathSearch.Edge[] {
                CitizenPathSearch.Edge.BLOCKED, CitizenPathSearch.Edge.UNAVAILABLE }) {
            var reads = new AtomicInteger();
            var failure = edge == CitizenPathSearch.Edge.UNAVAILABLE
                    ? CitizenPathSearch.Failure.INCOMPLETE : CitizenPathSearch.Failure.NO_PATH;
            assertTrue(CitizenPathSearch.findConstruction(TERRITORY, START, top, budget, noWalking, (from, to) -> {
                reads.incrementAndGet();
                return to.equals(broken) ? edge : CitizenPathSearch.Edge.PASSABLE;
            }).isErrAnd(failure::equals));
            assertEquals(5, reads.get());
        }
        assertEquals(10, CitizenPathSearch.findConstruction(TERRITORY, START, top, budget, noWalking,
                (from, to) -> CitizenPathSearch.Edge.PASSABLE).ok().toOptional().orElseThrow().distance());
    }

    @Test
    void tallShaftRespectsTerritoryClearanceAndTheExistingRouteLegBudget() {
        var budget = new MemoryBudget(0);
        CitizenPathSearch.Reader unread = (from, to) -> fail("do not query cells outside a route leg");
        for (var goal : new BlockPoint[] {
                new BlockPoint(0, 100, 0), new BlockPoint(0, 0, 0),
                new BlockPoint(21, 74, 0), new BlockPoint(0, 97, 0) }) {
            assertTrue(CitizenPathSearch.findConstruction(TERRITORY, START, goal, budget, unread, unread)
                    .isErrAnd(CitizenPathSearch.Failure.OUTSIDE_WINDOW::equals));
        }
        var outside = new BlockPoint(0, 100, 0);
        var inside = new BlockPoint(0, 95, 0);
        assertTrue(CitizenPathSearch.findConstruction(TERRITORY, outside, inside, budget, unread, unread)
                .isErrAnd(CitizenPathSearch.Failure.OUTSIDE_WINDOW::equals));
        var legEnd = new BlockPoint(0, 96, 0);
        assertEquals(CitizenRouteTask.MAX_STEPS, CitizenPathSearch.findConstruction(TERRITORY, START, legEnd,
                budget, unread, (from, to) -> CitizenPathSearch.Edge.PASSABLE)
                .ok().toOptional().orElseThrow().distance());
    }

    @Test
    void tallConstructionRouteCanEnterOrExitAShaftOnAnAdjacentDeck() {
        var deck = new BlockPoint(1, 74, 0);
        var top = new BlockPoint(0, 74, 0);
        var budget = new MemoryBudget(0);
        CitizenPathSearch.Reader shaft = (from, to) ->
                from.x() == 0 && to.x() == 0 ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
        CitizenPathSearch.Reader walk = (from, to) ->
                from.y() == 74 && to.y() == 74 ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
        assertEquals(new CitizenPathSearch.Route(new BlockPoint(0, 65, 0), 11),
                CitizenPathSearch.findConstruction(TERRITORY, START, deck, budget, walk, shaft)
                        .ok().toOptional().orElseThrow());
        assertEquals(new CitizenPathSearch.Route(top, 11),
                CitizenPathSearch.findConstruction(TERRITORY, deck, START, budget, walk, shaft)
                        .ok().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void tallConstructionRouteDoesNotAssumeAnUnloadedOrBlockedDeckIsWalkable() {
        var deck = new BlockPoint(1, 74, 0);
        var budget = new MemoryBudget(0);
        CitizenPathSearch.Reader shaft = (from, to) -> CitizenPathSearch.Edge.PASSABLE;
        CitizenPathSearch.Reader unknownTop = (from, to) ->
                to.equals(deck) ? CitizenPathSearch.Edge.UNAVAILABLE : CitizenPathSearch.Edge.BLOCKED;
        assertTrue(CitizenPathSearch.findConstruction(TERRITORY, START, deck, budget, unknownTop, shaft)
                .isErrAnd(CitizenPathSearch.Failure.INCOMPLETE::equals));
        assertTrue(CitizenPathSearch.findConstruction(TERRITORY, START, deck, budget,
                (a, b) -> CitizenPathSearch.Edge.BLOCKED, shaft)
                .isErrAnd(CitizenPathSearch.Failure.NO_PATH::equals));
        var beyondOneLeg = new BlockPoint(1, 96, 0);
        CitizenPathSearch.Reader unread = (from, to) -> fail("outside the bounded work leg");
        assertTrue(CitizenPathSearch.findConstruction(TERRITORY, START, beyondOneLeg, budget, unread, unread)
                .isErrAnd(CitizenPathSearch.Failure.OUTSIDE_WINDOW::equals));
    }

    @Test
    void constructionReachesTheFarSideAndDetoursWithoutExpandingOrdinaryWalks() {
        var goal = new BlockPoint(7, 64, 0);
        var blocked = new BlockPoint(3, 64, 0);
        var budget = new MemoryBudget(CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES);
        CitizenPathSearch.Reader level = (from, to) -> to.y() == START.y() && !blocked.equals(to)
                ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
        CitizenPathSearch.Reader noShaft = (from, to) -> CitizenPathSearch.Edge.BLOCKED;
        assertTrue(CitizenPathSearch.find(TERRITORY, START, goal, budget, level)
                .isErrAnd(CitizenPathSearch.Failure.OUTSIDE_WINDOW::equals));
        assertEquals(9, CitizenPathSearch.findConstruction(TERRITORY, START, goal, budget, level, noShaft)
                .ok().toOptional().orElseThrow().distance());
        assertTrue(CitizenPathSearch.findConstruction(TERRITORY, START, new BlockPoint(9, 64, 0), budget,
                (from, to) -> fail("outside construction radius"), noShaft)
                .isErrAnd(CitizenPathSearch.Failure.OUTSIDE_WINDOW::equals));
        assertTrue(CitizenPathSearch.findConstruction(TERRITORY, START, goal,
                new MemoryBudget(CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES - 1),
                (from, to) -> fail("unreserved search"), noShaft)
                .isErrAnd(CitizenPathSearch.Failure.MEMORY_REFUSED::equals));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void deterministicShortestDetourAndElevation() {
        var budget = memory();
        var goal = new BlockPoint(2, 64, 0);
        var blocked = new BlockPoint(1, 64, 0);
        var route = CitizenPathSearch.find(TERRITORY, START, goal, budget, (from, to) ->
                to.y() == 64 && !to.equals(blocked) ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED);
        assertEquals(new CitizenPathSearch.Route(new BlockPoint(0, 64, 1), 4),
                route.ok().toOptional().orElseThrow());
        var elevated = new BlockPoint(1, 65, 0);
        assertEquals(new CitizenPathSearch.Route(elevated, 1),
                CitizenPathSearch.find(TERRITORY, START, elevated, budget, (from, to) ->
                        to.equals(elevated) ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED)
                        .ok().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void oneSearchSelectsAReachableAlternativeAndNeverChoosesAnUnknownGoal() {
        var budget = memory();
        var blocked = new BlockPoint(1, 64, 0);
        var destination = new BlockPoint(0, 64, 2);
        var outside = new BlockPoint(5, 64, 0);
        var route = CitizenPathSearch.findAny(TERRITORY, START, Set.of(blocked, destination, outside), budget,
                (from, to) -> to.equals(blocked) ? CitizenPathSearch.Edge.UNAVAILABLE
                        : to.y() == START.y() ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED);
        assertEquals(new CitizenPathSearch.GoalRoute(destination, new CitizenPathSearch.Route(
                new BlockPoint(0, 64, 1), 2)), route.ok().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
        assertTrue(CitizenPathSearch.findAny(TERRITORY, START, Set.of(outside), budget,
                (from, to) -> fail("outside goal must not read terrain")).isErrAnd(
                        CitizenPathSearch.Failure.OUTSIDE_WINDOW::equals));
        assertEquals(new CitizenPathSearch.GoalRoute(START, new CitizenPathSearch.Route(START, 0)),
                CitizenPathSearch.findAny(TERRITORY, START, Set.of(START, outside), budget,
                        (from, to) -> fail("already at goal")).ok().toOptional().orElseThrow());
    }

    @Test
    void multiGoalSearchRejectsInvalidStartAndPreservesFailureSemantics() {
        var goal = new BlockPoint(1, 64, 0);
        var goals = Set.of(goal);
        var budget = memory();
        CitizenPathSearch.Reader never = (from, to) -> fail("inadmissible search must not read terrain");
        assertTrue(CitizenPathSearch.findAny(TERRITORY, new BlockPoint(0, 0, 0), goals, budget, never)
                .isErrAnd(CitizenPathSearch.Failure.OUTSIDE_WINDOW::equals));
        assertTrue(CitizenPathSearch.findAny(TERRITORY, START, Set.of(), budget, never)
                .isErrAnd(CitizenPathSearch.Failure.OUTSIDE_WINDOW::equals));
        assertTrue(CitizenPathSearch.findAny(TERRITORY, START, goals,
                new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES - 1), never)
                .isErrAnd(CitizenPathSearch.Failure.MEMORY_REFUSED::equals));
        assertTrue(CitizenPathSearch.findAny(TERRITORY, START, goals, budget,
                (from, to) -> CitizenPathSearch.Edge.BLOCKED).isErrAnd(CitizenPathSearch.Failure.NO_PATH::equals));
        assertTrue(CitizenPathSearch.findAny(TERRITORY, START, goals, budget,
                (from, to) -> CitizenPathSearch.Edge.UNAVAILABLE).isErrAnd(CitizenPathSearch.Failure.INCOMPLETE::equals));
        assertThrows(NullPointerException.class, () -> CitizenPathSearch.findAny(null, START, goals, budget, never));
        assertThrows(NullPointerException.class, () -> CitizenPathSearch.findAny(TERRITORY, null, goals, budget, never));
        assertThrows(NullPointerException.class, () -> CitizenPathSearch.findAny(TERRITORY, START, null, budget, never));
        assertThrows(NullPointerException.class, () -> CitizenPathSearch.findAny(TERRITORY, START, goals, null, never));
        assertThrows(NullPointerException.class, () -> CitizenPathSearch.findAny(TERRITORY, START, goals, budget, null));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void canChainFractionalFootholdsAcrossAnIntegerCellBoundary() {
        var slab = new BlockPoint(1, 64, 0);
        var landing = new BlockPoint(2, 65, 0);
        var footholds = java.util.Map.of(
                START, new CitizenFootSupport(START, new BlockPoint(0, 63, 0), 0),
                slab, new CitizenFootSupport(slab, slab, .5),
                landing, new CitizenFootSupport(landing, new BlockPoint(2, 64, 0), 0));
        var budget = memory();
        var route = CitizenPathSearch.find(TERRITORY, START, landing, budget, (from, to) -> {
            var next = footholds.get(to);
            if (next == null) return CitizenPathSearch.Edge.BLOCKED;
            return CitizenAscentRehearsal.plan(footholds.get(from), next, 1.8, .6, .6)
                    .isSomeAnd(plan -> plan.mode() == CitizenAscentRehearsal.Mode.STEP)
                    ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
        }).ok().toOptional().orElseThrow();
        assertEquals(new CitizenPathSearch.Route(slab, 2), route);
        assertEquals(64.5, footholds.get(route.next()).feet().y());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void incompleteIsNotAPathAndKnownDetourCanStillSucceed() {
        var budget = memory();
        var goal = new BlockPoint(2, 64, 0);
        var unknown = new BlockPoint(1, 64, 0);
        assertEquals(CitizenPathSearch.Failure.INCOMPLETE,
                CitizenPathSearch.find(TERRITORY, START, goal, budget, (from, to) ->
                        to.equals(unknown) ? CitizenPathSearch.Edge.UNAVAILABLE : CitizenPathSearch.Edge.BLOCKED)
                        .err().toOptional().orElseThrow());
        var route = CitizenPathSearch.find(TERRITORY, START, goal, budget, (from, to) -> {
            if (to.equals(unknown)) {
                return CitizenPathSearch.Edge.UNAVAILABLE;
            }
            return to.y() == 64 ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
        });
        assertEquals(4, route.ok().toOptional().orElseThrow().distance());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void exhaustsBoundedWindowAndReleasesScratchEvenOnCallbackFailure() {
        var budget = memory();
        var goal = new BlockPoint(4, 66, 4);
        var probes = new AtomicInteger();
        var outcome = CitizenPathSearch.find(TERRITORY, START, goal, budget, (from, to) -> {
            probes.incrementAndGet();
            assertTrue(Math.abs((long) to.x() - from.x()) + Math.abs((long) to.z() - from.z()) == 1);
            assertTrue(Math.abs((long) to.y() - from.y()) <= 1);
            assertEquals(CitizenPathSearch.SCRATCH_BYTES, budget.reservedBytes());
            return to.equals(goal) ? CitizenPathSearch.Edge.BLOCKED : CitizenPathSearch.Edge.PASSABLE;
        });
        assertEquals(CitizenPathSearch.Failure.NO_PATH, outcome.err().toOptional().orElseThrow());
        assertTrue(probes.get() >= CitizenPathSearch.MAX_CELLS - 1);
        assertTrue(probes.get() <= CitizenPathSearch.MAX_PROBES);
        assertEquals(0, budget.reservedBytes());
        assertThrows(IllegalStateException.class, () -> CitizenPathSearch.find(TERRITORY, START, goal,
                budget, (from, to) -> { throw new IllegalStateException("probe failed"); }));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void rejectsOutsideWindowAndMemoryWithoutReadingTerrain() {
        var budget = new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES - 1);
        CitizenPathSearch.Reader unused = (from, to) -> { throw new AssertionError("Unexpected read"); };
        var goal = new BlockPoint(1, 64, 0);
        assertEquals(CitizenPathSearch.Failure.MEMORY_REFUSED,
                CitizenPathSearch.find(TERRITORY, START, goal, budget, unused).err().toOptional().orElseThrow());
        assertEquals(new CitizenPathSearch.Route(START, 0),
                CitizenPathSearch.find(TERRITORY, START, START, budget, unused).ok().toOptional().orElseThrow());
        for (var outside : java.util.List.of(new BlockPoint(5, 64, 0), new BlockPoint(-5, 64, 0),
                new BlockPoint(0, 67, 0), new BlockPoint(0, 61, 0),
                new BlockPoint(0, 64, 5), new BlockPoint(0, 64, -5))) {
            assertEquals(CitizenPathSearch.Failure.OUTSIDE_WINDOW,
                    CitizenPathSearch.find(TERRITORY, START, outside, budget, unused).err().toOptional().orElseThrow());
        }
        assertEquals(CitizenPathSearch.Failure.OUTSIDE_WINDOW,
                CitizenPathSearch.find(TERRITORY, new BlockPoint(0, 0, 0), goal, budget, unused)
                        .err().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void clippedIntegerExtremesDoNotWrap() {
        var min = new BlockPoint(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE);
        var max = new BlockPoint(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
        var territory = new Cuboid(min, max);
        var budget = memory();
        var high = new BlockPoint(max.x(), max.y() - 1, max.z());
        var low = new BlockPoint(min.x(), min.y() + 1, min.z());
        for (var start : java.util.List.of(high, low)) {
            int dx = start.equals(high) ? -1 : 1;
            var target = new BlockPoint(start.x() + dx, start.y(), start.z());
            var route = CitizenPathSearch.find(territory, start, target, budget, (from, to) -> {
                assertTrue(Math.abs((long) to.x() - start.x()) <= 4);
                assertTrue(Math.abs((long) to.z() - start.z()) <= 4);
                assertTrue(Math.abs((long) to.y() - start.y()) <= 2);
                return CitizenPathSearch.Edge.PASSABLE;
            });
            assertEquals(new CitizenPathSearch.Route(target, 1), route.ok().toOptional().orElseThrow());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void searchesEveryCardinalDirectionAndHandlesIsolatedStart() {
        var budget = memory();
        for (var goal : java.util.List.of(new BlockPoint(1, 64, 0), new BlockPoint(-1, 64, 0),
                new BlockPoint(0, 64, 1), new BlockPoint(0, 64, -1), new BlockPoint(0, 63, -1))) {
            assertEquals(new CitizenPathSearch.Route(goal, 1),
                    CitizenPathSearch.find(TERRITORY, START, goal, budget, (from, to) ->
                            to.equals(goal) ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED)
                            .ok().toOptional().orElseThrow());
        }
        assertEquals(CitizenPathSearch.Failure.NO_PATH,
                CitizenPathSearch.find(TERRITORY, START, new BlockPoint(1, 64, 0), budget,
                        (from, to) -> CitizenPathSearch.Edge.BLOCKED).err().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void includesEveryWindowFaceAndClipsNarrowTerritory() {
        var budget = memory();
        for (var goal : java.util.List.of(new BlockPoint(4, 64, 0), new BlockPoint(-4, 64, 0),
                new BlockPoint(0, 64, 4), new BlockPoint(0, 64, -4),
                new BlockPoint(2, 66, 0), new BlockPoint(-2, 62, 0))) {
            var route = CitizenPathSearch.find(TERRITORY, START, goal, budget, (from, to) ->
                    CitizenPathSearch.Edge.PASSABLE).ok().toOptional().orElseThrow();
            assertEquals(Math.abs(goal.x()) + Math.abs(goal.z()), route.distance());
            assertEquals(1, Math.abs(route.next().x()) + Math.abs(route.next().z()));
        }
        var narrow = new Cuboid(new BlockPoint(0, 63, 0), new BlockPoint(2, 65, 0));
        var goal = new BlockPoint(2, 64, 0);
        assertEquals(new CitizenPathSearch.Route(new BlockPoint(1, 64, 0), 2),
                CitizenPathSearch.find(narrow, START, goal, budget, (from, to) -> {
                    assertTrue(narrow.contains(to));
                    assertEquals(64, to.y());
                    assertEquals(0, to.z());
                    return CitizenPathSearch.Edge.PASSABLE;
                }).ok().toOptional().orElseThrow());
        for (var outside : java.util.List.of(new BlockPoint(-1, 64, 0), new BlockPoint(3, 64, 0),
                new BlockPoint(0, 63, 0), new BlockPoint(0, 65, 0),
                new BlockPoint(0, 64, -1), new BlockPoint(0, 64, 1))) {
            assertEquals(CitizenPathSearch.Failure.OUTSIDE_WINDOW,
                    CitizenPathSearch.find(narrow, START, outside, budget, (from, to) -> {
                        throw new AssertionError("Outside territory must not be probed");
                    }).err().toOptional().orElseThrow());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void directedBlockedEdgeDoesNotPreventLaterArrivalThroughAnotherParent() {
        var budget = memory();
        var east = new BlockPoint(1, 64, 0);
        var south = new BlockPoint(0, 64, 1);
        var goal = new BlockPoint(1, 64, 1);
        var blockedRead = new AtomicInteger();
        var route = CitizenPathSearch.find(TERRITORY, START, goal, budget, (from, to) -> {
            if (from.equals(east) && to.equals(goal)) {
                blockedRead.incrementAndGet();
                return CitizenPathSearch.Edge.BLOCKED;
            }
            if ((from.equals(START) && (to.equals(east) || to.equals(south)))
                    || (from.equals(south) && to.equals(goal))) {
                return CitizenPathSearch.Edge.PASSABLE;
            }
            return CitizenPathSearch.Edge.BLOCKED;
        }).ok().toOptional().orElseThrow();
        assertEquals(1, blockedRead.get());
        assertEquals(new CitizenPathSearch.Route(south, 2), route);
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void rejectsNullContractsAndNullObservation() {
        var budget = memory();
        var goal = new BlockPoint(1, 64, 0);
        CitizenPathSearch.Reader reader = (from, to) -> null;
        assertThrows(NullPointerException.class, () -> CitizenPathSearch.find(null, START, goal, budget, reader));
        assertThrows(NullPointerException.class, () -> CitizenPathSearch.find(TERRITORY, null, goal, budget, reader));
        assertThrows(NullPointerException.class, () -> CitizenPathSearch.find(TERRITORY, START, null, budget, reader));
        assertThrows(NullPointerException.class, () -> CitizenPathSearch.find(TERRITORY, START, goal, null, reader));
        assertThrows(NullPointerException.class, () -> CitizenPathSearch.find(TERRITORY, START, goal, budget, null));
        assertThrows(NullPointerException.class, () -> CitizenPathSearch.find(TERRITORY, START, goal, budget, reader));
        assertEquals(0, budget.reservedBytes());
    }
    @Test
    void routeCanUseRungsOnlyThroughAnExplicitShaftProbe() {
        var foot = new BlockPoint(1, 64, 0);
        var middle = new BlockPoint(1, 65, 0);
        var top = new BlockPoint(1, 66, 0);
        var deck = new BlockPoint(2, 66, 0);
        var budget = memory();
        CitizenPathSearch.Reader ground = (from, to) ->
                from.equals(START) && to.equals(foot) || from.equals(top) && to.equals(deck)
                        ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
        assertTrue(CitizenPathSearch.find(TERRITORY, START, deck, budget, ground)
                .isErrAnd(CitizenPathSearch.Failure.NO_PATH::equals));
        var route = CitizenPathSearch.findWithScaffolding(TERRITORY, START, deck, budget, ground, (from, to) -> {
            assertEquals(from.x(), to.x());
            assertEquals(from.z(), to.z());
            assertEquals(1, Math.abs(to.y() - from.y()));
            return from.equals(foot) && to.equals(middle) || from.equals(middle) && to.equals(top)
                    ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
        }).ok().toOptional().orElseThrow();
        assertEquals(new CitizenPathSearch.Route(foot, 4), route);
        var unavailable = CitizenPathSearch.findWithScaffolding(TERRITORY, START, deck, budget, ground,
                (from, to) -> CitizenPathSearch.Edge.UNAVAILABLE);
        assertTrue(unavailable.isErrAnd(CitizenPathSearch.Failure.INCOMPLETE::equals));
        assertEquals(0, budget.reservedBytes());
    }
}
