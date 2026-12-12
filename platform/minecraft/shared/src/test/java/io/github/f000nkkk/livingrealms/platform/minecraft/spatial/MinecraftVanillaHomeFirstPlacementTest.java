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
                new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES),
                (from, to) -> from.y() == to.y() ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED)
                .ok().toOptional().orElseThrow();
        assertEquals(new BlockPoint(2, 0, 0), result.stance());
        assertEquals(2, result.approachSteps());
        assertEquals(2, result.retreatSteps());
    }

    @Test
    void doesNotAllowOneHalfOfTheGroupToOccupyTheRefugeHeadSpace() {
        var result = MinecraftVanillaHomeFirstPlacement.inspect(TERRITORY, REFUGE,
                List.of(new BlockPoint(1, 1, 0), new BlockPoint(0, 1, 0)), new MemoryBudget(0),
                (from, to) -> fail("invalid group reaches the refuge, so no search is allowed"));
        assertTrue(result.isErrAnd(CitizenPathSearch.Failure.NO_PATH::equals));
    }

    @Test
    void refusesWhenTheExistingTerrainOnlyPermitsGoingIn() {
        var result = MinecraftVanillaHomeFirstPlacement.inspect(TERRITORY, REFUGE, DOOR,
                new MemoryBudget(CitizenPathSearch.SCRATCH_BYTES),
                (from, to) -> from.y() == to.y() && to.x() > from.x()
                        ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED);
        assertTrue(result.isErrAnd(CitizenPathSearch.Failure.NO_PATH::equals));
    }
}
