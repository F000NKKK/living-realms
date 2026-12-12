package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.HashSet;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ShelterWorkStandTest {
    private static final BlockPoint TARGET = new BlockPoint(10, 64, 10);
    private static final Cuboid FOOTPRINT = new Cuboid(TARGET, new BlockPoint(14, 68, 14));
    private static final Cuboid TERRITORY = new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(20, 72, 20));

    @Test
    void constructionCanWorkFromItsRefugeButCannotFillTheRefuge() {
        var refuge = new BlockPoint(3, 64, 3);
        var outside = new BlockPoint(3, 64, 5);
        var head = new BlockPoint(3, 65, 3);
        var budget = new MemoryBudget(0);
        CitizenPathSearch.Reader noMotion = (from, to) -> fail("refuge is already reached");
        assertTrue(ShelterWorkStand.canRetreatViaScaffoldingAfterPlacement(
                TERRITORY, refuge, refuge, outside, budget, noMotion, noMotion, true));
        assertFalse(ShelterWorkStand.canRetreatViaScaffoldingAfterPlacement(
                TERRITORY, refuge, refuge, head, budget, noMotion, noMotion, true));
        assertFalse(ShelterWorkStand.canRetreatViaScaffoldingAfterPlacement(
                TERRITORY, refuge, refuge, outside, budget, noMotion, noMotion, false));
    }

    @Test
    void constructionRetreatCanCrossTheSiteButNotAnObstructedCorridor() {
        var stance = new BlockPoint(3, 64, 3);
        var refuge = new BlockPoint(9, 64, 3);
        var outside = new BlockPoint(3, 64, 4);
        var across = new BlockPoint(6, 65, 3);
        var budget = new MemoryBudget(512_000);
        CitizenPathSearch.Reader corridor = (from, to) ->
                to.y() == stance.y() && to.z() == stance.z() && to.x() >= stance.x() && to.x() <= refuge.x()
                        ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
        CitizenPathSearch.Reader noShaft = (from, to) -> CitizenPathSearch.Edge.BLOCKED;
        assertFalse(ShelterWorkStand.canRetreatViaScaffoldingAfterPlacement(
                TERRITORY, stance, refuge, outside, budget, corridor, noShaft, false));
        assertTrue(ShelterWorkStand.canRetreatViaScaffoldingAfterPlacement(
                TERRITORY, stance, refuge, outside, budget, corridor, noShaft, true));
        assertFalse(ShelterWorkStand.canRetreatViaScaffoldingAfterPlacement(
                TERRITORY, stance, refuge, across, budget, corridor, noShaft, true));
    }

    @Test
    void picksNearestDeterministicOutsideStandAndFallsThroughOccupiedCandidate() {
        var worker = new BlockPoint(7, 64, 8);
        var read = new ArrayList<BlockPoint>();
        var closest = new BlockPoint(7, 64, 10);
        var next = new BlockPoint(8, 64, 9);
        assertEquals(closest, ShelterWorkStand.find(TARGET, worker, FOOTPRINT, TERRITORY,
                point -> { read.add(point); return true; }).toOptional().orElseThrow());
        assertEquals(next, ShelterWorkStand.find(TARGET, worker, FOOTPRINT, TERRITORY,
                point -> !point.equals(closest)).toOptional().orElseThrow());
        assertEquals(next, ShelterWorkStand.find(TARGET, next, FOOTPRINT, TERRITORY,
                point -> true).toOptional().orElseThrow());
        assertEquals(read.size(), new HashSet<>(read).size());
        assertTrue(read.size() <= 25);
        assertTrue(read.stream().allMatch(p -> !FOOTPRINT.contains(p)));
    }

    @Test
    void rejectsGoalsOutsideTheWorkersRouteWindowBeforeReadingTerrain() {
        var edge = new BlockPoint(7, 64, 10);
        assertEquals(edge, ShelterWorkStand.find(TARGET, new BlockPoint(3, 64, 10), FOOTPRINT, TERRITORY,
                point -> { assertEquals(edge, point); return true; }).toOptional().orElseThrow());
        assertTrue(ShelterWorkStand.find(TARGET, new BlockPoint(2, 64, 10), FOOTPRINT, TERRITORY,
                point -> fail("outside the routing window must not read terrain")).isNone());
        assertTrue(ShelterWorkStand.find(TARGET, new BlockPoint(10, 64, 2), FOOTPRINT, TERRITORY,
                point -> fail("outside the routing window on Z must not read terrain")).isNone());
    }

    @Test
    void rejectsHeadInsideFootprintAndReducesReachByVerticalDistance() {
        var worker = new BlockPoint(10, 63, 10);
        var read = new ArrayList<BlockPoint>();
        assertTrue(ShelterWorkStand.find(TARGET, worker, FOOTPRINT, TERRITORY, point -> {
            read.add(point); return false;
        }).isNone());
        assertFalse(read.isEmpty());
        for (var point : read) {
            assertFalse(FOOTPRINT.contains(new BlockPoint(point.x(), point.y() + 1, point.z())));
            assertTrue(Math.abs(point.x() - 10) + Math.abs(point.z() - 10) <= 2);
        }
    }

    @Test
    void elevatedStandIsReachableWhenTheSameLevelCannotReachTheRoof() {
        var roof = new BlockPoint(10, 68, 10);
        var worker = new BlockPoint(8, 64, 10);
        var elevated = new BlockPoint(9, 66, 10);
        assertTrue(ShelterWorkStand.availableCells(roof, worker, FOOTPRINT, TERRITORY,
                point -> fail("same level is beyond reach")).isEmpty());
        var read = new HashSet<BlockPoint>();
        var candidates = ShelterWorkStand.availableRouteCells(roof, worker, FOOTPRINT, TERRITORY,
                point -> {
                    assertTrue(read.add(point));
                    assertEquals(66, point.y());
                    return point.equals(elevated);
                });
        assertEquals(java.util.Set.of(elevated), candidates);
        assertThrows(UnsupportedOperationException.class, () -> candidates.add(worker));
        var budget = new io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget(
                io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch.SCRATCH_BYTES);
        var route = io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch.findAny(
                TERRITORY, worker, candidates, budget, (from, to) ->
                        (from.equals(worker) && to.equals(new BlockPoint(8, 65, 9)))
                                || (from.equals(new BlockPoint(8, 65, 9)) && to.equals(new BlockPoint(9, 66, 9)))
                                || (from.equals(new BlockPoint(9, 66, 9)) && to.equals(elevated))
                                ? io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch.Edge.PASSABLE
                                : io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch.Edge.BLOCKED);
        assertEquals(new io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch.GoalRoute(elevated,
                new io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch.Route(
                        new BlockPoint(8, 65, 9), 3)), route.ok().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void threeDimensionalCandidatesRespectReachBodyAndTerritoryBeforeTerrainRead() {
        var worker = new BlockPoint(8, 64, 8);
        var read = new HashSet<BlockPoint>();
        var candidates = ShelterWorkStand.availableRouteCells(TARGET, worker, FOOTPRINT, TERRITORY,
                point -> {
                    assertTrue(read.add(point));
                    return true;
                });
        assertEquals(read, candidates);
        assertFalse(candidates.isEmpty());
        assertTrue(candidates.size() <= 63);
        assertTrue(candidates.stream().anyMatch(p -> p.y() < worker.y()));
        assertTrue(candidates.stream().anyMatch(p -> p.y() > worker.y()));
        for (var point : candidates) {
            assertTrue(Math.abs(point.y() - worker.y()) <= 2);
            assertTrue(Math.abs(point.x() - worker.x()) <= 4);
            assertTrue(Math.abs(point.z() - worker.z()) <= 4);
            assertTrue(Math.abs(point.x() - TARGET.x()) + Math.abs(point.y() - TARGET.y())
                    + Math.abs(point.z() - TARGET.z()) <= ShelterConstructionOrder.MAX_REACH);
            assertFalse(FOOTPRINT.contains(point));
            assertFalse(FOOTPRINT.contains(new BlockPoint(point.x(), point.y() + 1, point.z())));
            assertTrue(TERRITORY.contains(new BlockPoint(point.x(), point.y() - 1, point.z())));
            assertTrue(TERRITORY.contains(new BlockPoint(point.x(), point.y() + 1, point.z())));
        }
        assertTrue(ShelterWorkStand.availableRouteCells(TARGET, new BlockPoint(8, 71, 8),
                FOOTPRINT, TERRITORY, p -> fail("beyond vertical reach")).isEmpty());
        assertTrue(ShelterWorkStand.availableRouteCells(TARGET, new BlockPoint(8, 72, 8),
                FOOTPRINT, TERRITORY, p -> fail("body outside territory")).isEmpty());
        assertTrue(ShelterWorkStand.availableRouteCells(new BlockPoint(9, 64, 10), worker,
                FOOTPRINT, TERRITORY, p -> fail("target outside approved plan")).isEmpty());
    }

    @Test
    void equalWalkingDistancePrefersReachThenCoordinates() {
        var worker = new BlockPoint(8, 64, 9);
        var nearer = new BlockPoint(9, 64, 10);
        var farther = new BlockPoint(7, 64, 10);
        assertEquals(nearer, ShelterWorkStand.find(TARGET, worker, FOOTPRINT, TERRITORY,
                point -> point.equals(nearer) || point.equals(farther)).toOptional().orElseThrow());

        var left = new BlockPoint(8, 64, 9);
        var right = new BlockPoint(9, 64, 8);
        assertEquals(left, ShelterWorkStand.find(TARGET, new BlockPoint(8, 64, 8), FOOTPRINT, TERRITORY,
                point -> point.equals(left) || point.equals(right)).toOptional().orElseThrow());

        var north = new BlockPoint(8, 64, 9);
        var south = new BlockPoint(8, 64, 11);
        assertEquals(north, ShelterWorkStand.find(TARGET, new BlockPoint(7, 64, 10), FOOTPRINT, TERRITORY,
                point -> point.equals(north) || point.equals(south)).toOptional().orElseThrow());
    }

    @Test
    void allFourHorizontalBoundariesAndBothVerticalFacesMatchIndependentEnumeration() {
        var territory = new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(6, 70, 6));
        for (int x : new int[]{0, 4}) {
            for (int z : new int[]{0, 4}) {
                var footprint = new Cuboid(new BlockPoint(x, 62, z), new BlockPoint(x + 2, 66, z + 2));
                for (var target : java.util.List.of(footprint.min(), footprint.max())) {
                    for (int y : new int[]{61, 64, 69}) {
                        var worker = new BlockPoint(target.x(), y, target.z());
                        var expected = new HashSet<BlockPoint>();
                        for (int sy = 61; sy <= 69; sy++) {
                            for (int sx = 0; sx <= 6; sx++) {
                                for (int sz = 0; sz <= 6; sz++) {
                                    var stand = new BlockPoint(sx, sy, sz);
                                    var head = new BlockPoint(sx, sy + 1, sz);
                                    if (Math.abs(sy - y) <= 2 && Math.abs(sx - worker.x()) <= 4
                                            && Math.abs(sz - worker.z()) <= 4
                                            && Math.abs(sx - target.x()) + Math.abs(sy - target.y())
                                                    + Math.abs(sz - target.z()) <= ShelterConstructionOrder.MAX_REACH
                                            && !footprint.contains(stand) && !footprint.contains(head)) {
                                        expected.add(stand);
                                    }
                                }
                            }
                        }
                        var observed = new HashSet<BlockPoint>();
                        assertEquals(expected, ShelterWorkStand.availableRouteCells(target, worker, footprint,
                                territory, point -> { assertTrue(observed.add(point)); return true; }));
                        assertEquals(expected, observed);
                    }
                }
            }
        }
    }

    @Test
    void invalidFootprintAndWorkerRejectBeforeTerrainReads() {
        var worker = new BlockPoint(8, 64, 8);
        java.util.function.Predicate<BlockPoint> never = point -> fail("invalid geometry must not read terrain");
        assertTrue(ShelterWorkStand.availableRouteCells(TARGET, worker,
                new Cuboid(new BlockPoint(-1, 64, 0), FOOTPRINT.max()), TERRITORY, never).isEmpty());
        assertTrue(ShelterWorkStand.availableRouteCells(TARGET, worker,
                new Cuboid(TARGET, new BlockPoint(21, 68, 14)), TERRITORY, never).isEmpty());
        assertTrue(ShelterWorkStand.availableRouteCells(TARGET, new BlockPoint(-1, 64, 8),
                FOOTPRINT, TERRITORY, never).isEmpty());
        assertThrows(NullPointerException.class, () -> ShelterWorkStand.availableRouteCells(null, worker, FOOTPRINT, TERRITORY, never));
        assertThrows(NullPointerException.class, () -> ShelterWorkStand.availableRouteCells(TARGET, null, FOOTPRINT, TERRITORY, never));
        assertThrows(NullPointerException.class, () -> ShelterWorkStand.availableRouteCells(TARGET, worker, null, TERRITORY, never));
        assertThrows(NullPointerException.class, () -> ShelterWorkStand.availableRouteCells(TARGET, worker, FOOTPRINT, null, never));
        assertThrows(NullPointerException.class, () -> ShelterWorkStand.availableRouteCells(TARGET, worker, FOOTPRINT, TERRITORY, null));
    }

    @Test
    void rejectsOutOfBoundsAndHandlesExtremeCoordinatesWithoutWrapping() {
        assertTrue(ShelterWorkStand.find(TARGET, new BlockPoint(5, 60, 5), FOOTPRINT, TERRITORY,
                p -> fail("vertical bound must reject before querying")).isNone());
        var corner = new BlockPoint(Integer.MAX_VALUE, 64, Integer.MAX_VALUE);
        var area = new Cuboid(new BlockPoint(Integer.MAX_VALUE - 10, 60, Integer.MAX_VALUE - 10),
                new BlockPoint(Integer.MAX_VALUE, 70, Integer.MAX_VALUE));
        var footprint = new Cuboid(new BlockPoint(Integer.MAX_VALUE - 4, 64, Integer.MAX_VALUE - 4),
                new BlockPoint(Integer.MAX_VALUE, 68, Integer.MAX_VALUE));
        assertTrue(ShelterWorkStand.find(corner, new BlockPoint(Integer.MAX_VALUE - 5, 64, Integer.MAX_VALUE - 5),
                footprint, area, p -> fail("no point outside the plan can be reached from this corner")).isNone());
    }

    @Test
    void refusesToSealTheOnlyExitAtFeetOrHeadHeight() {
        var stand = new BlockPoint(5, 64, 5);
        var mouth = new BlockPoint(6, 64, 5);
        var refuge = new BlockPoint(7, 64, 5);
        var budget = new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES);
        CitizenPathSearch.Reader corridor = (from, to) ->
                to.y() == 64 && to.z() == 5 ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
        assertFalse(ShelterWorkStand.canRetreatAfterPlacement(TERRITORY, stand, refuge, mouth, budget, corridor));
        assertFalse(ShelterWorkStand.canRetreatAfterPlacement(TERRITORY, stand, refuge,
                new BlockPoint(6, 65, 5), budget, corridor));
        assertTrue(ShelterWorkStand.canRetreatAfterPlacement(TERRITORY, stand, refuge,
                new BlockPoint(6, 63, 5), budget, corridor));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void routeWindowAndTerritoryEdgesCannotAdmitOutsideStands() {
        for (int sign : new int[]{-1, 1}) {
            for (boolean xAxis : new boolean[]{false, true}) {
                var min = new BlockPoint(0, 60, 0);
                var max = new BlockPoint(10, 70, 10);
                var territory = new Cuboid(min, max);
                int edge = sign < 0 ? 0 : 10;
                var point = new BlockPoint(xAxis ? edge : 5, 64, xAxis ? 5 : edge);
                var footprint = new Cuboid(point, point);
                var worker = new BlockPoint(xAxis ? edge : 5, 64, xAxis ? 5 : edge);
                var candidates = ShelterWorkStand.availableRouteCells(point, worker, footprint, territory,
                        candidate -> { assertTrue(territory.contains(candidate)); return true; });
                assertFalse(candidates.isEmpty());
            }
        }
        // At the far edge of the horizontal routing window on Z, only
        // the nearer portion of the Manhattan ball is admissible.
        var far = new BlockPoint(10, 64, 14);
        assertFalse(ShelterWorkStand.availableRouteCells(TARGET, far, FOOTPRINT, TERRITORY, p -> true).isEmpty());
    }

    @Test
    void retreatObstructionOnlyCountsTheExactBodyColumnAndHeight() {
        var start = new BlockPoint(5, 64, 5);
        var refuge = new BlockPoint(7, 64, 5);
        var budget = new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES);
        CitizenPathSearch.Reader corridor = (from, to) ->
                to.y() == 64 && to.z() == 5 ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
        for (var harmless : java.util.List.of(new BlockPoint(5, 63, 5), new BlockPoint(5, 66, 5),
                new BlockPoint(5, 64, 6), new BlockPoint(6, 66, 5), new BlockPoint(7, 66, 5))) {
            assertTrue(ShelterWorkStand.canRetreatAfterPlacement(TERRITORY, start, refuge, harmless, budget, corridor));
        }
        assertFalse(ShelterWorkStand.canRetreatAfterPlacement(TERRITORY, start, refuge,
                new BlockPoint(5, 65, 5), budget, corridor));
        assertFalse(ShelterWorkStand.canRetreatAfterPlacement(TERRITORY, start, refuge,
                new BlockPoint(7, 65, 5), budget, corridor));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void acceptsADetourWithoutRequiringNewSupportAndRejectsAnUnverifiedExit() {
        var stand = new BlockPoint(5, 64, 5);
        var refuge = new BlockPoint(7, 64, 5);
        var closing = new BlockPoint(6, 64, 5);
        var budget = new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES);
        assertTrue(ShelterWorkStand.canRetreatAfterPlacement(TERRITORY, stand, refuge, closing, budget,
                (from, to) -> CitizenPathSearch.Edge.PASSABLE));
        assertFalse(ShelterWorkStand.canRetreatAfterPlacement(TERRITORY, stand, refuge, closing, budget,
                (from, to) -> CitizenPathSearch.Edge.UNAVAILABLE));
        assertFalse(ShelterWorkStand.canRetreatAfterPlacement(TERRITORY, stand, refuge, closing,
                new MemoryBudget(0), (from, to) -> fail("refused route budget must not read terrain")));
        assertFalse(ShelterWorkStand.canRetreatAfterPlacement(TERRITORY, stand, stand, closing, budget,
                (from, to) -> fail("refuge must be a distinct cell")));
        assertFalse(ShelterWorkStand.canRetreatAfterPlacement(TERRITORY, stand, refuge, stand, budget,
                (from, to) -> fail("the worker's occupied cell must stay clear")));
        assertFalse(ShelterWorkStand.canRetreatAfterPlacement(TERRITORY, stand, refuge, refuge, budget,
                (from, to) -> fail("the refuge must stay clear")));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void admitsARealShaftButRejectsSealingItsLandingOrSteps() {
        var stand = new BlockPoint(5, 65, 5);
        var landing = new BlockPoint(6, 65, 5);
        var base = new BlockPoint(6, 64, 5);
        var refuge = new BlockPoint(7, 64, 5);
        var build = new BlockPoint(5, 64, 6);
        var budget = new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES);
        CitizenPathSearch.Reader walk = (from, to) ->
                from.equals(stand) && to.equals(landing) || from.equals(base) && to.equals(refuge)
                        ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
        CitizenPathSearch.Reader shaft = (from, to) -> from.equals(landing) && to.equals(base)
                ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;

        assertFalse(ShelterWorkStand.canRetreatAfterPlacement(TERRITORY, stand, refuge, build, budget, walk));
        assertTrue(ShelterWorkStand.canRetreatViaScaffoldingAfterPlacement(
                TERRITORY, stand, refuge, build, budget, walk, shaft));
        for (var blocked : java.util.List.of(stand, landing, base, refuge, new BlockPoint(6, 66, 5))) {
            assertFalse(ShelterWorkStand.canRetreatViaScaffoldingAfterPlacement(
                    TERRITORY, stand, refuge, blocked, budget, walk, shaft));
        }
        assertFalse(ShelterWorkStand.canRetreatViaScaffoldingAfterPlacement(
                TERRITORY, stand, stand, build, budget, walk, shaft));
        assertFalse(ShelterWorkStand.canRetreatViaScaffoldingAfterPlacement(
                TERRITORY, stand, refuge, build, budget, walk, (from, to) -> CitizenPathSearch.Edge.UNAVAILABLE));
        assertEquals(0, budget.reservedBytes());
    }
}
