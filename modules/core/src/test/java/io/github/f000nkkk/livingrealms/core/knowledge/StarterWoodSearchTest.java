package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.StarterWoodSearch.Access.REACHABLE;
import static io.github.f000nkkk.livingrealms.core.knowledge.StarterWoodSearch.Cell.*;
import static io.github.f000nkkk.livingrealms.core.knowledge.StarterWoodSearch.Failure.*;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class StarterWoodSearchTest {
    private static final BlockPoint ROOT = p(5, 65, 5);
    private static final BlockPoint STOCK = p(10, 65, 5);
    private static final Cuboid GROVE = new Cuboid(p(0, 60, 0), p(12, 72, 12));
    private static final Cuboid TERRITORY = new Cuboid(p(-12, 58, -12), p(20, 84, 20));

    @Test
    void rootPagesCoverTheWholeSelectionWithoutUnboundedAllocation() {
        var selected = new Cuboid(p(4, 64, 4), p(7, 70, 7));
        assertEquals(List.of(p(5, 65, 5), p(6, 65, 5), p(5, 65, 6), p(6, 65, 6)),
                StarterWoodSearch.roots(selected));
        assertEquals(List.of(p(5, 65, 5), p(5, 66, 5)),
                StarterWoodSearch.roots(new Cuboid(p(4, 64, 4), p(6, 71, 6))));
        var full = new Cuboid(p(4, 64, 4), p(10, 71, 10));
        assertEquals(50, StarterWoodSearch.rootCount(full));
        var all = new java.util.HashSet<BlockPoint>();
        for (int page = 0; page < 4; page++) {
            var batch = StarterWoodSearch.roots(full, page);
            assertEquals(page == 3 ? 2 : 16, batch.size());
            for (var point : batch) {
                assertTrue(StarterWoodSearch.rootCandidate(full, point));
                assertTrue(all.add(point));
            }
        }
        assertEquals(50, all.size());
        assertTrue(all.contains(p(9, 66, 9)));
        assertEquals(StarterWoodSearch.roots(full).get(1), StarterWoodSearch.roots(full, 4).getFirst());
        assertEquals(StarterWoodSearch.roots(full, 3).getLast(), StarterWoodSearch.roots(full, -1).getFirst());
        assertEquals(1, StarterWoodSearch.rootCount(new Cuboid(p(4, 64, 4), p(6, 70, 6))));
        for (var rejected : List.of(
                new Cuboid(p(4, 64, 4), p(5, 70, 7)),
                new Cuboid(p(4, 64, 4), p(7, 70, 5)),
                new Cuboid(p(4, 64, 4), p(7, 69, 7)),
                new Cuboid(p(Integer.MIN_VALUE, 64, Integer.MIN_VALUE), p(Integer.MAX_VALUE, 70, Integer.MAX_VALUE)),
                new Cuboid(p(Integer.MIN_VALUE, Integer.MIN_VALUE, 0), p(Integer.MAX_VALUE, Integer.MAX_VALUE, 4)))) {
            assertEquals(0, StarterWoodSearch.rootCount(rejected));
            assertTrue(StarterWoodSearch.roots(rejected).isEmpty());
            assertFalse(StarterWoodSearch.rootCandidate(rejected, ROOT));
        }
        assertFalse(StarterWoodSearch.rootCandidate(full, full.min()));
        assertFalse(StarterWoodSearch.rootCandidate(full, p(5, 67, 5)));
        var wide = new Cuboid(p(Integer.MIN_VALUE, 64, 4), p(Integer.MAX_VALUE, 70, 7));
        assertEquals(8_589_934_588L, StarterWoodSearch.rootCount(wide));
        var last = StarterWoodSearch.roots(wide, (StarterWoodSearch.rootCount(wide) - 1) / 16);
        assertEquals(p(Integer.MAX_VALUE - 1, 65, 6), last.getLast());
        assertTrue(StarterWoodSearch.roots(wide, Long.MIN_VALUE).size() <= StarterWoodSearch.MAX_ROOTS);
        assertTrue(StarterWoodSearch.roots(wide, Long.MAX_VALUE).size() <= StarterWoodSearch.MAX_ROOTS);
    }

    @Test
    void refillDemandUsesOnlyObservedLogsAndRoomForACompleteTree() {
        assertTrue(StarterWoodSearch.needsRestock(new StarterWoodSearch.Stock(STOCK, 0, 64), 8));
        assertTrue(StarterWoodSearch.needsRestock(new StarterWoodSearch.Stock(STOCK, 4, 4), 8));
        assertTrue(StarterWoodSearch.needsRestock(new StarterWoodSearch.Stock(STOCK, 7, 5), 8));
        assertFalse(StarterWoodSearch.needsRestock(new StarterWoodSearch.Stock(STOCK, 8, 64), 8));
        assertFalse(StarterWoodSearch.needsRestock(new StarterWoodSearch.Stock(STOCK, 9, 64), 8));
        assertFalse(StarterWoodSearch.needsRestock(new StarterWoodSearch.Stock(STOCK, 4, 3), 8));
        assertThrows(IllegalArgumentException.class,
                () -> StarterWoodSearch.needsRestock(new StarterWoodSearch.Stock(STOCK, 0, 64), 0));
        assertThrows(NullPointerException.class, () -> StarterWoodSearch.needsRestock(null, 8));
    }

    @Test
    void refusesUnknownStockFullStockAndNoDemandBeforeReadingAnyTerrain() {
        StarterWoodSearch.Terrain never = at -> fail("terrain was read");
        StarterWoodSearch.Route noRoute = (from, to) -> fail("route was read");
        var unknown = StarterWoodSearch.find(List.of(ROOT), GROVE, TERRITORY, none(), 8, never, noRoute);
        assertEquals(STOCK_UNKNOWN, unknown.err().toOptional().orElseThrow());
        assertEquals(STOCK_UNKNOWN, StarterWoodSearch.find(List.of(ROOT), GROVE, TERRITORY,
                some(new StarterWoodSearch.Stock(p(22, 65, 5), 0, 64)), 8, never, noRoute)
                .err().toOptional().orElseThrow());
        assertEquals(NO_DEMAND, StarterWoodSearch.find(List.of(ROOT), GROVE, TERRITORY,
                stock(8, 64), 8, never, noRoute).err().toOptional().orElseThrow());
        assertEquals(NO_ROOM, StarterWoodSearch.find(List.of(ROOT), GROVE, TERRITORY,
                stock(0, 3), 8, never, noRoute).err().toOptional().orElseThrow());
        for (var roots : List.of(List.<BlockPoint>of(), Collections.nCopies(17, ROOT))) {
            assertEquals(BAD_ROOTS, StarterWoodSearch.find(roots, GROVE, TERRITORY,
                    stock(0, 64), 8, never, noRoute).err().toOptional().orElseThrow());
        }
        assertThrows(IllegalArgumentException.class,
                () -> StarterWoodSearch.find(List.of(ROOT), GROVE, TERRITORY, stock(0, 64), 0, never, noRoute));
        assertThrows(IllegalArgumentException.class, () -> new StarterWoodSearch.Stock(STOCK, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new StarterWoodSearch.Stock(STOCK, 0, -1));
    }

    @Test
    void skipsUnloadedRootAndBlockedTravelAndRequiresTheSameVerifiedDestination() {
        var world = oak(ROOT, 4);
        var unknownRoot = p(2, 65, 2);
        world.put(p(2, 64, 2), UNAVAILABLE);
        var calls = new ArrayList<BlockPoint>();
        var result = StarterWoodSearch.find(List.of(unknownRoot, ROOT), GROVE, TERRITORY,
                stock(2, 4), 8, terrain(world), (stance, stock) -> {
                    assertEquals(STOCK, stock);
                    calls.add(stance);
                    return switch (calls.size()) {
                        case 1 -> StarterWoodSearch.Access.BLOCKED;
                        case 2 -> StarterWoodSearch.Access.UNAVAILABLE;
                        default -> REACHABLE;
                    };
                });
        assertEquals(List.of(p(6, 65, 5), p(4, 65, 5), p(5, 65, 6)), calls);
        assertEquals(new StarterWoodSearch.Work(ROOT, 4, p(5, 65, 6), STOCK),
                result.ok().toOptional().orElseThrow());
    }

    @Test
    void unloadingRequiresAdjacentLevelOrOneBlockHeightAndDoesNotWrap() {
        assertTrue(StarterWoodSearch.stockAdjacent(p(9, 65, 5), STOCK));
        assertTrue(StarterWoodSearch.stockAdjacent(p(10, 64, 6), STOCK));
        assertTrue(StarterWoodSearch.stockAdjacent(p(11, 66, 5), STOCK));
        assertFalse(StarterWoodSearch.stockAdjacent(p(10, 65, 5), STOCK));
        assertFalse(StarterWoodSearch.stockAdjacent(p(9, 65, 4), STOCK));
        assertFalse(StarterWoodSearch.stockAdjacent(p(9, 63, 5), STOCK));
        assertFalse(StarterWoodSearch.stockAdjacent(p(10, 67, 6), STOCK));
        assertFalse(StarterWoodSearch.stockAdjacent(p(Integer.MIN_VALUE, 65, 5), p(Integer.MAX_VALUE, 65, 5)));
    }

    @Test
    void freshHarvestReceiptsDoNotClaimEarlierOrAmbiguousGroundItems() {
        var old = new UUID(0, 1);
        var a = new UUID(0, 2);
        var b = new UUID(0, 3);
        var c = new UUID(0, 4);
        var d = new UUID(0, 5);
        var e = new UUID(0, 6);
        var f = new UUID(0, 7);
        var four = List.of(a, b, c, d);
        var five = List.of(a, b, c, d, e);
        assertEquals(four, StarterWoodSearch.freshDropIds(List.of(old), List.of(a, old, b, c, d), 4, 4));
        assertEquals(five, StarterWoodSearch.freshDropIds(List.of(), five, 5, 5));
        assertTrue(StarterWoodSearch.freshDropIds(List.of(), four, 4, 5).isEmpty());
        assertTrue(StarterWoodSearch.freshDropIds(List.of(), List.of(a, b, c), 3, 3).isEmpty());
        assertTrue(StarterWoodSearch.freshDropIds(List.of(), List.of(a, b, c, d, e, f), 6, 6).isEmpty());
        assertTrue(StarterWoodSearch.freshDropIds(Collections.nCopies(32, old), four, 4, 4).isEmpty());
        assertTrue(StarterWoodSearch.freshDropIds(List.of(), Collections.nCopies(32, old), 4, 4).isEmpty());
        assertEquals(four, StarterWoodSearch.freshDropIds(Collections.nCopies(31, old), four, 4, 4));
        var almostFull = new ArrayList<>(Collections.nCopies(27, old));
        almostFull.addAll(four);
        assertEquals(four, StarterWoodSearch.freshDropIds(List.of(old), almostFull, 4, 4));
        almostFull.add(old);
        assertTrue(StarterWoodSearch.freshDropIds(List.of(old), almostFull, 4, 4).isEmpty());
        assertTrue(StarterWoodSearch.freshDropIds(List.of(), List.of(a, a, b, c), 4, 4).isEmpty());
        assertTrue(StarterWoodSearch.freshDropIds(List.of(), five, 4, 4).isEmpty());
        assertTrue(StarterWoodSearch.freshDropIds(List.of(a), four, 4, 4).isEmpty());
        assertThrows(UnsupportedOperationException.class,
                () -> StarterWoodSearch.freshDropIds(List.of(), four, 4, 4).clear());
    }

    @Test
    void queuedWorkNeverRetargetsAndRequiresLiveNeedAndDepartureRoute() {
        var world = oak(ROOT, 4);
        var expected = new StarterWoodSearch.Work(ROOT, 4, p(6, 65, 5), STOCK);
        assertTrue(StarterWoodSearch.matches(expected, GROVE, TERRITORY, stock(0, 4), 8,
                terrain(world), (stance, barrel) -> {
                    assertEquals(expected.stance(), stance);
                    assertEquals(STOCK, barrel);
                    return REACHABLE;
                }));
        assertFalse(StarterWoodSearch.matches(expected, GROVE, TERRITORY, stock(8, 4), 8,
                terrain(world), (a, b) -> fail()));
        assertFalse(StarterWoodSearch.matches(expected, GROVE, TERRITORY,
                some(new StarterWoodSearch.Stock(p(11, 65, 5), 0, 64)), 8, terrain(world), (a, b) -> fail()));
        assertFalse(StarterWoodSearch.matches(expected, GROVE, TERRITORY, stock(0, 4), 8,
                terrain(world), (a, b) -> StarterWoodSearch.Access.BLOCKED));
        assertFalse(StarterWoodSearch.matches(expected, GROVE, TERRITORY, stock(0, 5), 8,
                terrain(oak(ROOT, 5)), (a, b) -> REACHABLE));
        world.put(expected.stance(), NATURAL_OAK_LEAVES);
        assertFalse(StarterWoodSearch.matches(expected, GROVE, TERRITORY, stock(0, 4), 8,
                terrain(world), (a, b) -> fail("the other stances aren't authorized")));
    }

    @Test
    void refusesPostsWallsConnectedBranchesAndCrownsWithInsufficientEvidence() {
        var world = oak(ROOT, 5);
        assertEquals(NO_TREE, structuralFailure(world, 4)); // four vacant slots do not accommodate five logs
        world.put(p(5, 64, 5), SOLID);
        assertEquals(NO_TREE, structuralFailure(world, 64));
        world.put(p(5, 64, 5), ROOT_SOIL);
        world.put(p(6, 68, 5), OAK_TRUNK);
        assertEquals(NO_TREE, structuralFailure(world, 64));
        world.put(p(6, 68, 5), StarterWoodSearch.Cell.BLOCKED);
        assertEquals(NO_TREE, structuralFailure(world, 64));
        world.put(p(6, 68, 5), NATURAL_OAK_LEAVES);
        world.put(p(6, 70, 5), AIR);
        assertEquals(NO_TREE, structuralFailure(world, 64));
        world.put(p(6, 70, 5), NATURAL_OAK_LEAVES);
        world.put(p(5, 70, 5), OAK_TRUNK);
        assertEquals(NO_TREE, structuralFailure(world, 64));
        world.put(p(5, 70, 5), AIR);
        world.put(p(5, 68, 5), AIR);
        assertEquals(NO_TREE, structuralFailure(world, 64));
    }

    @Test
    void neverUsesUnloadedEvidenceAsClearOrExtrapolatesFromOneKnownRoute() {
        for (var at : List.of(p(5, 64, 5), p(5, 68, 5), p(5, 70, 5), p(4, 68, 5), p(6, 70, 5))) {
            var world = oak(ROOT, 5);
            world.put(at, UNAVAILABLE);
            assertEquals(INCOMPLETE, failure(world, 64));
        }
        var world = oak(ROOT, 5);
        world.put(p(6, 64, 5), UNAVAILABLE);
        world.put(p(4, 64, 5), AIR);
        world.put(p(5, 64, 6), ROOT_SOIL);
        world.put(p(5, 65, 6), NATURAL_OAK_LEAVES);
        world.put(p(5, 66, 4), NATURAL_OAK_LEAVES);
        assertEquals(INCOMPLETE, failure(world, 64));
        world.put(p(6, 64, 5), AIR);
        assertEquals(NO_TREE, failure(world, 64));
        world.put(p(5, 65, 6), AIR);
        var result = StarterWoodSearch.find(List.of(ROOT), GROVE, TERRITORY, stock(0, 64), 8,
                terrain(world), (from, to) -> StarterWoodSearch.Access.UNAVAILABLE);
        assertEquals(INCOMPLETE, result.err().toOptional().orElseThrow());
    }

    @Test
    void excludesGrovesAndTerritoryEdgesWithoutCoordinateWrapAndBoundsWorstCaseReads() {
        var never = (StarterWoodSearch.Terrain) at -> fail("unsafe coordinate " + at);
        for (var r : List.of(p(0, 65, 5), p(12, 65, 5), p(5, 65, 0), p(5, 65, 12),
                p(5, 60, 5), p(5, 68, 5), p(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE))) {
            assertEquals(NO_TREE, StarterWoodSearch.find(List.of(r), GROVE, TERRITORY,
                    stock(0, 64), 8, never, (a, b) -> fail()).err().toOptional().orElseThrow());
        }
        var subset = new Cuboid(p(5, 60, 4), p(11, 72, 8));
        assertEquals(NO_TREE, StarterWoodSearch.find(List.of(ROOT), GROVE, subset,
                stock(0, 64), 8, never, (a, b) -> fail()).err().toOptional().orElseThrow());

        var world = oak(ROOT, 5);
        var reads = new int[1];
        var routes = new int[1];
        var result = StarterWoodSearch.find(Collections.nCopies(StarterWoodSearch.MAX_ROOTS, ROOT),
                GROVE, TERRITORY, stock(0, 64), 8, at -> {
                    assertTrue(GROVE.contains(at));
                    reads[0]++;
                    return terrain(world).read(at);
                }, (a, b) -> {
                    routes[0]++;
                    return StarterWoodSearch.Access.BLOCKED;
                });
        assertEquals(NO_TREE, result.err().toOptional().orElseThrow());
        assertEquals(StarterWoodSearch.MAX_TERRAIN_READS, reads[0]);
        assertEquals(4 * StarterWoodSearch.MAX_ROOTS, routes[0]);
    }

    @Test
    void leavesObstructFeetAndHeadButNotTheSpaceOverTheWorker() {
        var stands = List.of(p(6, 65, 5), p(4, 65, 5), p(5, 65, 6), p(5, 65, 4));
        for (var blocked : stands) {
            for (int offset : new int[]{0, 1, 2}) {
                var world = oak(ROOT, 5);
                world.put(p(blocked.x(), blocked.y() + offset, blocked.z()), NATURAL_OAK_LEAVES);
                world.put(p(blocked.x(), blocked.y() - 1, blocked.z()), ROOT_SOIL);
                var result = StarterWoodSearch.find(List.of(ROOT), GROVE, TERRITORY, stock(0, 64), 8,
                        terrain(world), (feet, barrel) -> feet.equals(blocked) ? REACHABLE : StarterWoodSearch.Access.BLOCKED);
                if (offset > 1) assertEquals(blocked, result.ok().toOptional().orElseThrow().stance());
                else assertEquals(NO_TREE, result.err().toOptional().orElseThrow());
            }
        }
    }

    @Test
    void admitsTheHighestSupportedRootAndThreeSidedNaturalCrown() {
        var highRoot = p(5, 67, 5);
        var world = oak(highRoot, 5);
        world.put(p(5, 72, 6), NATURAL_OAK_LEAVES);
        var result = StarterWoodSearch.find(List.of(highRoot), GROVE, TERRITORY,
                stock(0, 5), 8, terrain(world), (feet, barrel) -> REACHABLE);
        assertEquals(new StarterWoodSearch.Work(highRoot, 5, p(6, 67, 5), STOCK),
                result.ok().toOptional().orElseThrow());
    }

    private static StarterWoodSearch.Failure structuralFailure(HashMap<BlockPoint, StarterWoodSearch.Cell> world, int free) {
        return StarterWoodSearch.find(List.of(ROOT), GROVE, TERRITORY, stock(0, free), 8,
                terrain(world), (a, b) -> fail("invalid terrain is never offered to route planning")).err().toOptional().orElseThrow();
    }

    private static StarterWoodSearch.Failure failure(HashMap<BlockPoint, StarterWoodSearch.Cell> world, int free) {
        return StarterWoodSearch.find(List.of(ROOT), GROVE, TERRITORY, stock(0, free), 8,
                terrain(world), (a, b) -> StarterWoodSearch.Access.BLOCKED).err().toOptional().orElseThrow();
    }

    private static Option<StarterWoodSearch.Stock> stock(int count, int free) {
        return some(new StarterWoodSearch.Stock(STOCK, count, free));
    }

    private static StarterWoodSearch.Terrain terrain(HashMap<BlockPoint, StarterWoodSearch.Cell> world) {
        return at -> world.getOrDefault(at, AIR);
    }

    private static HashMap<BlockPoint, StarterWoodSearch.Cell> oak(BlockPoint root, int h) {
        int x = root.x(), y = root.y(), z = root.z();
        var result = new HashMap<BlockPoint, StarterWoodSearch.Cell>();
        result.put(p(x, y - 1, z), ROOT_SOIL);
        for (int i = 0; i < h; i++) result.put(p(x, y + i, z), OAK_TRUNK);
        result.put(p(x, y + h, z), NATURAL_OAK_LEAVES);
        result.put(p(x + 1, y + h, z), NATURAL_OAK_LEAVES);
        result.put(p(x - 1, y + h, z), NATURAL_OAK_LEAVES);
        result.put(p(x + 1, y - 1, z), SOLID);
        result.put(p(x - 1, y - 1, z), SOLID);
        result.put(p(x, y - 1, z + 1), SOLID);
        result.put(p(x, y - 1, z - 1), SOLID);
        return result;
    }

    private static BlockPoint p(int x, int y, int z) {
        return new BlockPoint(x, y, z);
    }

    @Test
    void pickupStancesIncludeReachableSidesAndLowerGroundButNotDistantTiles() {
        var here = new BlockPoint(1, 0, 0);
        var candidates = StarterWoodSearch.pickupStances(here, .95, .19, .5, 2.25);
        assertEquals(here, candidates.getFirst());
        assertTrue(candidates.contains(new BlockPoint(0, 0, 0)));
        assertTrue(candidates.contains(new BlockPoint(1, -1, 0)));
        assertFalse(candidates.contains(new BlockPoint(2, 0, 0)));
        assertEquals(candidates.size(), new java.util.HashSet<>(candidates).size());
    }

    @Test
    void pickupStancesNeverPrioritizeAnOutOfReachCurrentPosition() {
        var far = new BlockPoint(100, 0, 100);
        var candidates = StarterWoodSearch.pickupStances(far, .5, 0, .5, 1);
        assertFalse(candidates.contains(far));
        assertEquals(new BlockPoint(0, 0, 0), candidates.getFirst());
    }
}
