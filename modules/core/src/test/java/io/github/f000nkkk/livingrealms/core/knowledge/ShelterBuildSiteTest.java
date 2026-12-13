package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite.Sample.*;
import static org.junit.jupiter.api.Assertions.*;

final class ShelterBuildSiteTest {
    private static final BlockPoint ORIGIN = new BlockPoint(8, 64, 8);
    private static final BlockPoint REFUGE = new BlockPoint(7, 65, 10);
    private static final Cuboid PLOT = new Cuboid(ORIGIN, new BlockPoint(12, 68, 12));
    private static final Cuboid SITE = new Cuboid(new BlockPoint(6, 63, 6), new BlockPoint(14, 69, 14));
    private static final NamespacedId COBBLE = new NamespacedId("minecraft", "cobblestone");
    private static final NamespacedId STONE = new NamespacedId("livingrealms", "stone");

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

    private static ShelterBuildSite.Sample terrain(BlockPoint p) {
        if (!SITE.contains(p)) return UNKNOWN;
        return p.y() == 63 || (p.y() == 64 && !PLOT.contains(p)) ? SOLID_SUPPORT : OPEN;
    }

    private static boolean connected(Set<BlockPoint> blocks, BlockPoint wanted) {
        var queue = new ArrayDeque<BlockPoint>();
        var seen = new HashSet<BlockPoint>();
        queue.add(REFUGE);
        seen.add(REFUGE);
        while (!queue.isEmpty()) {
            var p = queue.removeFirst();
            if (wanted.equals(p)) return true;
            for (var n : List.of(new BlockPoint(p.x()+1,p.y(),p.z()), new BlockPoint(p.x()-1,p.y(),p.z()),
                    new BlockPoint(p.x(),p.y(),p.z()+1), new BlockPoint(p.x(),p.y(),p.z()-1))) {
                if (terrain(n) != OPEN || blocks.contains(n)
                        || blocks.contains(new BlockPoint(n.x(), n.y()+1, n.z()))) continue;
                var floor = new BlockPoint(n.x(), n.y()-1, n.z());
                if ((terrain(floor) == SOLID_SUPPORT || blocks.contains(floor)) && seen.add(n)) queue.add(n);
            }
        }
        return false;
    }

    @Test
    void plansACompleteCubeUsingOnlyTheLocalHaloAndStopsIfAnExitLosesItsSupport() {
        var model = model();
        var cube = new Cuboid(new BlockPoint(8, 64, 8), new BlockPoint(9, 65, 9));
        var halo = new Cuboid(new BlockPoint(6, 63, 6), new BlockPoint(10, 68, 10));
        var refuge = new BlockPoint(7, 64, 8);
        var floor = new BlockPoint(7, 63, 8);
        var reads = new HashSet<BlockPoint>();
        var memory = new MemoryBudget(5000);
        var result = ShelterBuildSite.planSection(model, cube, halo, refuge, 1024, memory,
                COBBLE::equals, point -> {
                    assertTrue(halo.contains(point));
                    assertTrue(reads.add(point));
                    return point.y() == 63 ? SOLID_SUPPORT : OPEN;
                });
        assertTrue(result.isOk(), result.toString());
        assertEquals(150, reads.size());
        var order = result.ok().toOptional().orElseThrow().order();
        assertEquals(7, order.size()); // Four floor, three walls, one verified open interior.
        assertTrue(order.stream().allMatch(step -> cube.contains(model.cellAt(step.cellIndex()).point())));
        assertTrue(ShelterBuildSite.planSection(model, cube, halo, refuge, 1024, memory,
                COBBLE::equals, point -> point.equals(floor) ? UNKNOWN : point.y() == 63 ? SOLID_SUPPORT : OPEN)
                .isErrAnd(ShelterBuildPlan.Failure.INVALID_INPUT::equals));
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void validatesSectionHaloAndBothBudgetStagesBeforePublishingAnything() {
        var model = model();
        var cube = new Cuboid(ORIGIN, new BlockPoint(9, 65, 9));
        var halo = new Cuboid(new BlockPoint(6, 63, 6), new BlockPoint(10, 68, 10));
        var refuge = new BlockPoint(7, 64, 8);
        var memory = new MemoryBudget(5000);
        ShelterBuildSite.Reader unreadable = point -> fail("invalid section cannot read terrain");
        for (var invalid : List.of(
                new Cuboid(halo.min(), new BlockPoint(24, 68, 10)),
                new Cuboid(halo.min(), new BlockPoint(10, 68, 24)),
                new Cuboid(halo.min(), new BlockPoint(10, 74, 10)),
                new Cuboid(new BlockPoint(9, 63, 6), halo.max()),
                new Cuboid(halo.min(), new BlockPoint(8, 68, 10)),
                new Cuboid(new BlockPoint(8, 63, 6), halo.max()),
                new Cuboid(new BlockPoint(6, 64, 6), halo.max()))) {
            assertTrue(ShelterBuildSite.planSection(model, cube, invalid, refuge, 1024, memory,
                    COBBLE::equals, unreadable).isErrAnd(ShelterBuildPlan.Failure.INVALID_INPUT::equals));
        }
        var highRefuge = new BlockPoint(7, 68, 8);
        assertTrue(ShelterBuildSite.planSection(model, cube, halo, highRefuge, 1024, memory,
                COBBLE::equals, unreadable).isErrAnd(ShelterBuildPlan.Failure.INVALID_INPUT::equals));
        assertTrue(ShelterBuildSite.planSection(model, cube, halo, refuge, 0, memory,
                COBBLE::equals, unreadable).isErrAnd(ShelterBuildPlan.Failure.INVALID_INPUT::equals));
        assertTrue(ShelterBuildSite.planSection(model, cube, halo, refuge, 1024, memory,
                material -> false, unreadable).isErrAnd(ShelterBuildPlan.Failure.INVALID_INPUT::equals));
        var tiny = new MemoryBudget(899);
        assertTrue(ShelterBuildSite.planSection(model, cube, halo, refuge, 1024, tiny,
                COBBLE::equals, unreadable).isErrAnd(ShelterBuildPlan.Failure.MEMORY_REFUSED::equals));
        var haloOnly = new MemoryBudget(900);
        assertTrue(ShelterBuildSite.planSection(model, cube, halo, refuge, 1024, haloOnly,
                COBBLE::equals, point -> point.y() == 63 ? SOLID_SUPPORT : OPEN)
                .isErrAnd(ShelterBuildPlan.Failure.MEMORY_REFUSED::equals));
        assertEquals(0, memory.reservedBytes());
        assertEquals(0, haloOnly.reservedBytes());
    }

    @Test
    void plansAndIndependentlyReplaysAllNinetySixBlocksOverASiteWithAnInitiallyMissingFloor() {
        var model = model();
        var budget = new MemoryBudget(512_000);
        var sampled = new HashSet<BlockPoint>();
        var result = ShelterBuildSite.plan(model, SITE, REFUGE, ShelterBuildPlan.MAX_ATTEMPTS, budget,
                COBBLE::equals, point -> { assertTrue(sampled.add(point)); return terrain(point); });
        assertTrue(result.isOk(), result.toString());
        var schedule = result.ok().toOptional().orElseThrow();
        assertEquals(9 * 9 * 7, sampled.size());
        assertEquals(96, schedule.size());
        var placed = new HashSet<BlockPoint>();
        int roof = 0;
        for (var placement : schedule) {
            var cell = model.cellAt(placement.cellIndex());
            assertTrue(connected(placed, placement.stance()), "approach to " + cell);
            assertTrue(placed.add(cell.point()));
            assertTrue(connected(placed, placement.stance()), "return from " + cell);
            if (cell.role() == ShelterPlan.Role.ROOF) roof++;
        }
        assertEquals(25, roof);
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void existingDeckSupportsAllWorkWithoutBecomingOpenOrScheduledForCleanup() {
        var model = model();
        var budget = new MemoryBudget(512_000);
        var deck = new BlockPoint(REFUGE.x(), REFUGE.y() - 1, REFUGE.z());
        var result = ShelterBuildSite.planAutomatically(model, SITE, REFUGE, 512, budget,
                COBBLE::equals, p -> p.equals(deck) ? EXISTING_DECK : terrain(p), 0, true);
        assertTrue(result.isOk(), result.toString());
        var schedule = result.ok().toOptional().orElseThrow();
        assertEquals(96, schedule.permanent().size());
        assertTrue(schedule.install().isEmpty());
        assertTrue(schedule.remove().isEmpty());
        assertEquals(ShelterBuildPlan.Failure.INVALID_INPUT,
                ShelterBuildSite.planAutomatically(model, SITE, REFUGE, 512, budget, COBBLE::equals,
                        p -> p.equals(deck) ? OBSTRUCTION : terrain(p), 0, true).err().toOptional().orElseThrow());
        assertEquals(ShelterBuildPlan.Failure.INVALID_INPUT,
                ShelterBuildSite.planAutomatically(model, SITE, REFUGE, 512, budget, COBBLE::equals,
                        p -> p.equals(REFUGE) ? EXISTING_DECK : terrain(p), 0, true).err().toOptional().orElseThrow());
        assertEquals(ShelterBuildPlan.Failure.CLEARANCE_UNVERIFIED,
                ShelterBuildSite.planAutomatically(model, SITE, REFUGE, 512, budget, COBBLE::equals,
                        p -> p.equals(ORIGIN) ? EXISTING_DECK : terrain(p), 0, true).err().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void temporaryWalkwayIsOnlyUsedAfterOrdinaryRefusalAndHasSafeReverseCleanup() {
        var model = model();
        var budget = new MemoryBudget(512_000);
        var refuge = new BlockPoint(6, 65, 10);
        var bridge = new BlockPoint(7, 64, 10);
        ShelterBuildSite.Reader trench = p -> p.x() == 7 && p.y() == 64 ? OPEN : terrain(p);
        var ordinary = ShelterBuildSite.plan(model, SITE, refuge, 1024, budget, COBBLE::equals, trench);
        assertTrue(ordinary.isErr());
        var result = ShelterBuildSite.planWithSupports(model, SITE, refuge, 1024, budget,
                COBBLE::equals, trench, List.of(bridge), 1);
        assertTrue(result.isOk(), result.toString());
        var schedule = result.ok().toOptional().orElseThrow();
        assertEquals(96, schedule.permanent().size());
        assertEquals(List.of(bridge), schedule.install().stream().map(ShelterBuildSite.SupportAction::point).toList());
        assertEquals(List.of(bridge), schedule.remove().stream().map(ShelterBuildSite.SupportAction::point).toList());
        var lastTwo = schedule.permanent().subList(94, 96).stream()
                .map(action -> model.cellAt(action.cellIndex()).point()).collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of(new BlockPoint(8, 65, 10), new BlockPoint(8, 66, 10)), lastTwo,
                "keep the access column beside the walkway open until other blocks are done");
        assertNotEquals(new BlockPoint(7, 65, 10), schedule.remove().getFirst().stance());
        assertThrows(UnsupportedOperationException.class, () -> schedule.install().clear());
        assertTrue(ShelterBuildSite.planWithSupports(model, SITE, refuge, 1024, budget,
                COBBLE::equals, trench, List.of(bridge), 0).isErr());
        var ordinaryWithFallback = ShelterBuildSite.planWithSupports(model, SITE, REFUGE, 1024, budget,
                COBBLE::equals, ShelterBuildSiteTest::terrain, List.of(bridge), 1)
                .ok().toOptional().orElseThrow();
        assertTrue(ordinaryWithFallback.install().isEmpty());
        assertTrue(ordinaryWithFallback.remove().isEmpty());
        assertEquals(96, ordinaryWithFallback.permanent().size());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void automaticFallbackFindsAOneBlockCrossingAndPrefersNoTemporaryBlocks() {
        var model = model();
        var budget = new MemoryBudget(512_000);
        var refuge = new BlockPoint(6, 65, 10);
        ShelterBuildSite.Reader trench = p -> p.x() == 7 && p.y() == 64 ? OPEN : terrain(p);
        var samples = new HashSet<BlockPoint>();
        var result = ShelterBuildSite.planAutomatically(model, SITE, refuge, 1024, budget,
                COBBLE::equals, p -> { assertTrue(samples.add(p)); return trench.read(p); }, 1, false);
        assertTrue(result.isOk(), result.toString());
        var schedule = result.ok().toOptional().orElseThrow();
        assertEquals(9 * 9 * 7, samples.size());
        assertEquals(96, schedule.permanent().size());
        assertEquals(1, schedule.install().size());
        var support = schedule.install().getFirst().point();
        assertEquals(7, support.x());
        assertEquals(64, support.y());
        assertEquals(support, schedule.remove().getFirst().point());
        assertNotEquals(new BlockPoint(support.x(), support.y() + 1, support.z()), schedule.remove().getFirst().stance());
        var repeated = ShelterBuildSite.planAutomatically(model, SITE, refuge, 1024, budget,
                COBBLE::equals, trench, 1, false).ok().toOptional().orElseThrow();
        assertEquals(schedule, repeated);
        assertTrue(ShelterBuildSite.planAutomatically(model, SITE, refuge, 1024, budget,
                COBBLE::equals, trench, 0, false).isErr());
        assertTrue(ShelterBuildSite.planAutomatically(model, SITE, refuge, 1024, budget,
                COBBLE::equals, p -> p.x() == 7 && p.y() == 64 ? UNKNOWN : terrain(p), 1, false).isErr());
        var normal = ShelterBuildSite.planAutomatically(model, SITE, REFUGE, 1024, budget,
                COBBLE::equals, ShelterBuildSiteTest::terrain, 16, false).ok().toOptional().orElseThrow();
        assertTrue(normal.install().isEmpty());
        assertTrue(normal.remove().isEmpty());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void unreachableAirBelowTheSiteDoesNotHideTheCrossing() {
        var site = new Cuboid(new BlockPoint(0, 62, -1), new BlockPoint(15, 69, 15));
        var refuge = new BlockPoint(5, 64, 10);
        var gap = new BlockPoint(6, 63, 10);
        ShelterBuildSite.Reader cut = point -> {
            if (point.z() <= 3) return OPEN;
            if (point.y() == 62 && point.x() == 6) return OBSTRUCTION;
            if (point.y() == 64 && point.x() >= 7 && !PLOT.contains(point)) return SOLID_SUPPORT;
            if (point.y() == 63 && point.x() != 6) return SOLID_SUPPORT;
            return OPEN;
        };
        var budget = new MemoryBudget(512_000);
        assertTrue(ShelterBuildSite.planAutomatically(model(), site, refuge, 512, budget,
                COBBLE::equals, cut, 0, true).isErr());
        var result = ShelterBuildSite.planAutomatically(model(), site, refuge, 512, budget,
                COBBLE::equals, cut, 1, true);
        assertTrue(result.isOk(), result.toString());
        var schedule = result.ok().toOptional().orElseThrow();
        assertEquals(96, schedule.permanent().size());
        assertEquals(1, schedule.install().size());
        var bridge = schedule.install().getFirst().point();
        assertEquals(gap.x(), bridge.x());
        assertEquals(gap.y(), bridge.y());
        assertEquals(bridge, schedule.remove().getFirst().point());
        // A floating full cube is geometrically viable, but the same single
        // block cannot be built as scaffolding without its own network.
        assertTrue(ShelterBuildSite.planWithScaffolding(model(), site, refuge, 512, budget,
                COBBLE::equals, cut, 1).isErr());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void findsCompleteFlatStarterRouteUsingOnlySafeExteriorCornerStands() {
        var site = new Cuboid(new BlockPoint(6, 62, 6), new BlockPoint(14, 70, 14));
        var refuge = new BlockPoint(6, 64, 10);
        var budget = new MemoryBudget(512_000);
        ShelterBuildSite.Reader flat = point -> point.y() <= 63 ? SOLID_SUPPORT : OPEN;
        var corners = Set.of(new BlockPoint(7, 64, 8), new BlockPoint(7, 64, 12),
                new BlockPoint(13, 64, 8), new BlockPoint(13, 64, 12));
        var reused = new BlockPoint(7, 64, 8);
        var blocked = new BlockPoint(13, 64, 12);
        var model = model();
        assertTrue(ShelterBuildSite.planAutomatically(model, site, refuge, 512, budget,
                COBBLE::equals, flat, 3, true).isErr());

        var sampled = new HashSet<BlockPoint>();
        var schedule = ShelterBuildSite.planWithScaffolding(model, site, refuge, 512, budget,
                COBBLE::equals, point -> { assertTrue(sampled.add(point)); return flat.read(point); }, 4)
                .ok().toOptional().orElseThrow();
        assertEquals(9 * 9 * 9, sampled.size(), "do not re-read the live site during fallback");
        assertEquals(96, schedule.permanent().size());
        var points = schedule.install().stream().map(ShelterBuildSite.SupportAction::point).toList();
        assertEquals(corners, new HashSet<>(points));
        assertEquals(4, points.size());
        assertEquals(points.reversed(), schedule.remove().stream().map(ShelterBuildSite.SupportAction::point).toList());
        assertEquals(96, schedule.permanent().stream().map(ShelterBuildPlan.Placement::cellIndex).distinct().count());
        for (var removal : schedule.remove()) {
            var removed = removal.point();
            assertNotEquals(new BlockPoint(removed.x(), removed.y() + 1, removed.z()), removal.stance());
        }

        var alternate = ShelterBuildSite.planWithScaffolding(model, site, refuge, 512, budget,
                COBBLE::equals, point -> point.equals(reused) ? SOLID_SUPPORT
                        : point.equals(blocked) ? UNKNOWN : flat.read(point), 3)
                .ok().toOptional().orElseThrow();
        var alternateSupports = alternate.install().stream().map(ShelterBuildSite.SupportAction::point).toList();
        assertEquals(3, alternateSupports.size());
        assertFalse(alternateSupports.contains(reused), "never schedule existing supports for removal");
        assertFalse(alternateSupports.contains(blocked), "never install over unknown terrain");
        assertTrue(alternateSupports.contains(new BlockPoint(12, 64, 13)), "try the other side of a corner");
        assertEquals(alternateSupports.reversed(), alternate.remove().stream().map(ShelterBuildSite.SupportAction::point).toList());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void comparesCompletePlansByMovesAndStartsPermanentWorkFromTheLastSupport() {
        var site = new Cuboid(new BlockPoint(6, 62, 6), new BlockPoint(14, 70, 14));
        var refuge = new BlockPoint(6, 64, 10);
        var model = model();
        ShelterBuildSite.Reader flat = point -> point.y() <= 63 ? SOLID_SUPPORT : OPEN;
        var schedule = ShelterBuildSite.planWithScaffolding(model, site, refuge, 512,
                new MemoryBudget(512_000), COBBLE::equals, flat, 4).ok().toOptional().orElseThrow();
        assertEquals(96, schedule.permanent().size());
        assertEquals(schedule.install().getLast().stance(), schedule.permanent().getFirst().stance());
        var occupied = new HashSet<BlockPoint>();
        var here = refuge;
        int moves = 0;
        for (var support : schedule.install()) {
            moves += countMoves(site, occupied, here, support.stance());
            occupied.add(support.point());
            here = support.stance();
            assertTrue(countMoves(site, occupied, here, refuge) >= 0);
        }
        for (var step : schedule.permanent()) {
            moves += countMoves(site, occupied, here, step.stance());
            occupied.add(model.cellAt(step.cellIndex()).point());
            here = step.stance();
            assertTrue(countMoves(site, occupied, here, refuge) >= 0);
        }
        moves += countMoves(site, occupied, here, refuge);
        assertTrue(moves <= 170, "the baseline needed 340 transitions including return; got " + moves);
    }

    private static int countMoves(Cuboid site, Set<BlockPoint> occupied, BlockPoint start, BlockPoint goal) {
        var queue = new ArrayDeque<BlockPoint>();
        var distance = new java.util.HashMap<BlockPoint, Integer>();
        assertTrue(walkable(site, occupied, start));
        assertTrue(walkable(site, occupied, goal));
        queue.add(start);
        distance.put(start, 0);
        while (!queue.isEmpty()) {
            var from = queue.removeFirst();
            int moves = distance.get(from);
            if (from.equals(goal)) return moves;
            for (var side : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                for (int dy = -1; dy <= 1; dy++) {
                    var to = new BlockPoint(from.x() + side[0], from.y() + dy, from.z() + side[1]);
                    if (distance.containsKey(to) || !walkable(site, occupied, to)) continue;
                    var lower = dy < 0 ? to : from;
                    if (dy != 0 && occupied.contains(new BlockPoint(lower.x(), lower.y() + 2, lower.z()))) continue;
                    distance.put(to, moves + 1);
                    queue.addLast(to);
                }
            }
        }
        throw new AssertionError("No route between " + start + " and " + goal);
    }

    private static boolean walkable(Cuboid site, Set<BlockPoint> occupied, BlockPoint point) {
        if (!site.contains(point) || point.y() <= 63 || point.y() >= site.max().y() || occupied.contains(point)) return false;
        int x = point.x(), y = point.y(), z = point.z();
        return !occupied.contains(new BlockPoint(x, y + 1, z))
                && (y == 64 || occupied.contains(new BlockPoint(x, y - 1, z)));
    }

    @Test
    void rejectsInvalidTemporaryAllowanceAndUnapprovedExplicitSupports() {
        var model = model();
        var budget = new MemoryBudget(512_000);
        var refuge = new BlockPoint(6, 65, 10);
        ShelterBuildSite.Reader trench = p -> p.x() == 7 && p.y() == 64 ? OPEN : terrain(p);
        for (int allowance : new int[]{-1, ShelterBuildSite.MAX_TEMPORARY_SUPPORTS + 1}) {
            assertEquals(ShelterBuildPlan.Failure.INVALID_INPUT,
                    ShelterBuildSite.planAutomatically(model, SITE, refuge, 1024, budget,
                            COBBLE::equals, p -> fail("invalid allowance must not sample"), allowance, false)
                            .err().toOptional().orElseThrow());
        }
        for (var point : List.of(ORIGIN, new BlockPoint(7, 65, 10),
                new BlockPoint(6, 64, 10), new BlockPoint(5, 64, 10))) {
            assertEquals(ShelterBuildPlan.Failure.INVALID_INPUT,
                    ShelterBuildSite.planWithSupports(model, SITE, refuge, 1024, budget,
                            COBBLE::equals, trench, List.of(point), 1).err().toOptional().orElseThrow());
        }
        assertEquals(ShelterBuildPlan.Failure.NO_SCHEDULE,
                ShelterBuildSite.planWithSupports(model, SITE, refuge, 1024, budget,
                        COBBLE::equals, p -> p.equals(new BlockPoint(13, 64, 10)) ? OPEN : trench.read(p),
                        List.of(new BlockPoint(13, 64, 10)), 1)
                        .err().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void steppedModelCanWorkFromDifferentHeightsAndKeepsUnknownTerrainClosed() {
        var model = model();
        var budget = new MemoryBudget(512_000);
        var lower = new BlockPoint(6, 64, 6);
        ShelterBuildSite.Reader steppedTerrain = p -> p.equals(lower) ? OPEN : terrain(p);
        // Flat search cannot leave the single low cell: all adjacent
        // ground-level cells are solid. Stepped search can use the higher rim.
        assertTrue(ShelterBuildSite.plan(model, SITE, lower, 1024, budget, COBBLE::equals, steppedTerrain).isErr());
        var result = ShelterBuildSite.planWithSteppedSupports(model, SITE, lower,
                ShelterBuildPlan.MAX_ATTEMPTS, budget, COBBLE::equals, steppedTerrain, List.of(), 0);
        assertTrue(result.isOk(), result.toString());
        var schedule = result.ok().toOptional().orElseThrow();
        assertEquals(96, schedule.permanent().size());
        assertTrue(schedule.install().isEmpty());
        assertTrue(schedule.permanent().stream().anyMatch(placement -> placement.stance().y() > lower.y()));
        var obstructed = ShelterBuildSite.planWithSteppedSupports(model, SITE, lower, 1024, budget,
                COBBLE::equals, p -> p.equals(new BlockPoint(6, 66, 6)) ? OBSTRUCTION : steppedTerrain.read(p),
                List.of(), 0);
        assertTrue(obstructed.isErr());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void refusesUnknownOrBlockedFootprintAndDoesNotSearchAnUnverifiedSite() {
        var model = model();
        var budget = new MemoryBudget(512_000);
        for (var obstruction : List.of(UNKNOWN, OBSTRUCTION)) {
            var result = ShelterBuildSite.plan(model, SITE, REFUGE, 512, budget, COBBLE::equals,
                    p -> p.equals(ORIGIN) ? obstruction : terrain(p));
            assertEquals(ShelterBuildPlan.Failure.CLEARANCE_UNVERIFIED, result.err().toOptional().orElseThrow());
        }
        var result = ShelterBuildSite.plan(model, SITE, REFUGE, 512, budget, COBBLE::equals,
                p -> p.equals(REFUGE) ? UNKNOWN : terrain(p));
        assertEquals(ShelterBuildPlan.Failure.INVALID_INPUT, result.err().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void validatesBoundsMaterialsAndBudgetsBeforeReadingAndReturnsNoPartialSchedule() {
        var model = model();
        var budget = new MemoryBudget(512_000);
        ShelterBuildSite.Reader unread = p -> fail("invalid site must not be sampled");
        for (var site : List.of(new Cuboid(new BlockPoint(Integer.MIN_VALUE, 63, 6), SITE.max()),
                new Cuboid(SITE.min(), new BlockPoint(14, 69, Integer.MAX_VALUE)),
                new Cuboid(SITE.min(), new BlockPoint(14, Integer.MAX_VALUE, 14)), PLOT)) {
            assertEquals(ShelterBuildPlan.Failure.INVALID_INPUT,
                    ShelterBuildSite.plan(model, site, REFUGE, 512, budget, COBBLE::equals, unread)
                            .err().toOptional().orElseThrow());
        }
        assertEquals(ShelterBuildPlan.Failure.INVALID_INPUT,
                ShelterBuildSite.plan(model, SITE, REFUGE, 512, budget, b -> false, unread)
                        .err().toOptional().orElseThrow());
        assertEquals(ShelterBuildPlan.Failure.MEMORY_REFUSED,
                ShelterBuildSite.plan(model, SITE, REFUGE, 512, new MemoryBudget(0), COBBLE::equals, unread)
                        .err().toOptional().orElseThrow());
        assertEquals(ShelterBuildPlan.Failure.SEARCH_LIMIT,
                ShelterBuildSite.plan(model, SITE, REFUGE, 1, budget, COBBLE::equals, ShelterBuildSiteTest::terrain)
                        .err().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
    }
}
