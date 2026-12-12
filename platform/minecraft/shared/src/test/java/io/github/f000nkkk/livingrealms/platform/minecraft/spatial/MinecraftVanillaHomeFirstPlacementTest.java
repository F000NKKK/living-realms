package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.List;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftVanillaHomeFirstPlacementTest {
    private static final Cuboid TERRITORY = new Cuboid(new BlockPoint(-8, -3, -8), new BlockPoint(8, 3, 8));
    private static final BlockPoint REFUGE = new BlockPoint(0, 0, 0);
    private static final List<BlockPoint> DOOR = List.of(new BlockPoint(4, 0, 0), new BlockPoint(4, 1, 0));

    @Test
    void picksAStanceReachableBeforeAndAfterBothCells() {
        var result = MinecraftVanillaHomeFirstPlacement.inspect(TERRITORY, REFUGE, DOOR,
                new MemoryBudget(CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES),
                (from, to) -> from.y() == to.y() ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED, point -> true)
                .ok().toOptional().orElseThrow();
        assertEquals(new BlockPoint(2, 0, 0), result.stance());
        assertEquals(2, result.approachSteps());
        assertEquals(2, result.retreatSteps());
    }

    @Test
    void doesNotAllowOneHalfOfTheGroupToOccupyTheRefugeHeadSpace() {
        var result = MinecraftVanillaHomeFirstPlacement.inspect(TERRITORY, REFUGE,
                List.of(new BlockPoint(1, 1, 0), new BlockPoint(0, 1, 0)), new MemoryBudget(0),
                (from, to) -> fail("invalid group reaches the refuge, so no search is allowed"), point -> true);
        assertTrue(result.isErrAnd(CitizenPathSearch.Failure.NO_PATH::equals));
    }

    @Test
    void refusesWhenTheExistingTerrainOnlyPermitsGoingIn() {
        var result = MinecraftVanillaHomeFirstPlacement.inspect(TERRITORY, REFUGE, DOOR,
                new MemoryBudget(CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES),
                (from, to) -> from.y() == to.y() && to.x() > from.x()
                        ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED, point -> true);
        assertTrue(result.isErrAnd(CitizenPathSearch.Failure.NO_PATH::equals));
    }
    @Test
    void earlierBlockCanCloseTheOnlyRouteToTheNextGroup() {
        var groups = List.of(List.of(new BlockPoint(2, 0, 0)), List.of(new BlockPoint(6, 0, 0)));
        var result = MinecraftVanillaHomeFirstPlacement.inspectPrefix(TERRITORY, REFUGE, groups,
                new MemoryBudget(CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES + VanillaHomeTerrainCache.SCRATCH_BYTES),
                (from, to) -> from.y() == to.y() && to.z() == 0
                        ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED, point -> true, (stance, targets, prior) -> true);
        assertEquals(new MinecraftVanillaHomeFirstPlacement.Prefix(1, 2), result);
    }

    @Test
    void laterGroupNeverPassesIfAnEarlierTargetIsOccupied() {
        var first = new BlockPoint(2, 0, 0);
        var groups = List.of(List.of(first), List.of(new BlockPoint(3, 0, 0)));
        var result = MinecraftVanillaHomeFirstPlacement.inspectPrefix(TERRITORY, REFUGE, groups,
                new MemoryBudget(CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES + VanillaHomeTerrainCache.SCRATCH_BYTES),
                (from, to) -> fail("occupied target must be rejected before walking"), point -> !first.equals(point), (stance, targets, prior) -> true);
        assertEquals(new MinecraftVanillaHomeFirstPlacement.Prefix(0, 2), result);
    }

    @Test
    void keepsBothGroupsWhenThePreviousBlocksDoNotTrapTheWorker() {
        var groups = List.of(List.of(new BlockPoint(2, 0, 0)), List.of(new BlockPoint(6, 0, 0)));
        var result = MinecraftVanillaHomeFirstPlacement.inspectPrefix(TERRITORY, REFUGE, groups,
                new MemoryBudget(CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES + VanillaHomeTerrainCache.SCRATCH_BYTES),
                (from, to) -> from.y() == to.y() ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED,
                point -> true, (stance, targets, prior) -> true);
        assertEquals(new MinecraftVanillaHomeFirstPlacement.Prefix(2, 2), result);
    }

    @Test
    void canApproachAndRetreatFromAStanceBeyondTheOrdinaryWalkingWindow() {
        var stance = new BlockPoint(5, 0, 0);
        var target = new BlockPoint(8, 0, 0);
        var result = MinecraftVanillaHomeFirstPlacement.inspect(TERRITORY, REFUGE, List.of(target),
                new MemoryBudget(CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES),
                (from, to) -> from.y() == to.y() && from.z() == 0 && to.z() == 0
                        ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED,
                stance::equals).ok().toOptional().orElseThrow();
        assertEquals(stance, result.stance());
        assertEquals(5, result.approachSteps());
        assertEquals(5, result.retreatSteps());
    }

    @Test
    void doesNotUseAnObscuredRefugeEvenWhenItIsWithinReach() {
        var result = MinecraftVanillaHomeFirstPlacement.inspect(TERRITORY, REFUGE,
                List.of(new BlockPoint(3, 0, 0)), new MemoryBudget(CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES),
                (from, to) -> from.y() == to.y() ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED,
                point -> !point.equals(REFUGE)).ok().toOptional().orElseThrow();
        assertEquals(1, result.approachSteps());
        assertEquals(1, result.retreatSteps());
    }

    @Test
    void virtualConstructionOverridesTheCacheWithoutCachingTheVirtualObstruction() {
        var target = new BlockPoint(1, 0, 0);
        var head = new BlockPoint(1, 1, 0);
        var placed = new java.util.HashSet<BlockPoint>();
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        var cache = new VanillaHomeTerrainCache(REFUGE, (from, to) -> {
            reads.incrementAndGet();
            return CitizenPathSearch.Edge.PASSABLE;
        }, 2);
        var reader = MinecraftVanillaHomeFirstPlacement.overlay(cache, placed);
        assertEquals(CitizenPathSearch.Edge.PASSABLE, reader.read(REFUGE, target));
        placed.add(head);
        assertEquals(CitizenPathSearch.Edge.BLOCKED, reader.read(REFUGE, target));
        assertEquals(CitizenPathSearch.Edge.BLOCKED, reader.read(target, REFUGE));
        placed.clear();
        assertEquals(CitizenPathSearch.Edge.PASSABLE, reader.read(target, REFUGE));
        assertEquals(CitizenPathSearch.Edge.PASSABLE, reader.read(REFUGE, target));
        assertEquals(CitizenPathSearch.Edge.UNAVAILABLE, reader.read(target, new BlockPoint(2, 0, 0)));
        assertEquals(2, reads.get());
    }

    @Test
    void refusalToReserveTheTerrainCacheDoesNotReadTheWorld() {
        var groups = List.of(List.of(new BlockPoint(1, 0, 0)));
        var budget = new MemoryBudget(VanillaHomeTerrainCache.SCRATCH_BYTES - 1);
        assertEquals(new MinecraftVanillaHomeFirstPlacement.Prefix(0, 1),
                MinecraftVanillaHomeFirstPlacement.inspectPrefix(TERRITORY, REFUGE, groups, budget,
                        (from, to) -> fail("must not read any edges"), point -> fail("must not check targets"),
                        (stance, targets, prior) -> fail("must not trace rays")));
        assertEquals(0, budget.reservedBytes());
    }
}
