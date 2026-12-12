package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftVanillaHomeAccessTest {
    private static final Cuboid TERRITORY = new Cuboid(new BlockPoint(-8, -3, -8), new BlockPoint(8, 3, 8));
    private static final Cuboid FOOTPRINT = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(2, 0, 2));
    private static final BlockPoint START = new BlockPoint(3, 0, 1);
    private static final BlockPoint LANDING = new BlockPoint(-1, 0, 1);

    @Test
    void walksAroundTheFootprintAndChecksTheReverseSeparately() {
        var route = MinecraftVanillaHomeAccess.inspect(TERRITORY, FOOTPRINT, START, LANDING,
                new MemoryBudget(CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES),
                (from, to) -> from.y() == to.y() ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED)
                .ok().toOptional().orElseThrow();
        assertEquals(8, route.approachSteps());
        assertEquals(8, route.retreatSteps());
        var oneWay = MinecraftVanillaHomeAccess.inspect(TERRITORY, FOOTPRINT, START, LANDING,
                new MemoryBudget(CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES),
                (from, to) -> from.y() == to.y() && !from.equals(LANDING)
                        ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED);
        assertTrue(oneWay.isErrAnd(CitizenPathSearch.Failure.NO_PATH::equals));
    }

    @Test
    void refusesWhenTheOnlyOpeningWillBeBuiltOver() {
        var result = MinecraftVanillaHomeAccess.inspect(TERRITORY, FOOTPRINT, START, LANDING,
                new MemoryBudget(CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES),
                (from, to) -> from.y() == to.y() && to.z() == 1
                        ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED);
        assertTrue(result.isErrAnd(CitizenPathSearch.Failure.NO_PATH::equals));
    }
}
