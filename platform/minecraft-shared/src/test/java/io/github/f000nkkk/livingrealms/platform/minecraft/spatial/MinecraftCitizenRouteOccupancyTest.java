package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPopulation;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class MinecraftCitizenRouteOccupancyTest {
    @Test
    void includesOnlyOtherPositionedCitizensInsideTheLocalWindow() {
        var settlement = new UUID(0, 10);
        var walker = new UUID(0, 1);
        var start = new BlockPoint(Integer.MAX_VALUE, 64, 0);
        var nearby = new BlockPoint(Integer.MAX_VALUE - 4, 66, -4);
        var snapshot = List.of(
                new CitizenPosition.State(new CitizenPopulation.Identity(walker, settlement), some(start)),
                state(2, settlement, nearby),
                state(3, settlement, new BlockPoint(Integer.MAX_VALUE - 5, 64, 0)),
                state(4, settlement, new BlockPoint(Integer.MAX_VALUE, 67, 1)),
                state(5, settlement, new BlockPoint(Integer.MIN_VALUE, 64, 0)),
                new CitizenPosition.State(new CitizenPopulation.Identity(new UUID(0, 6), settlement), none()));
        assertEquals(Set.of(nearby), MinecraftRealmZones.occupiedRouteCells(snapshot, walker, start));
    }

    private static CitizenPosition.State state(long id, UUID settlement, BlockPoint point) {
        return new CitizenPosition.State(new CitizenPopulation.Identity(new UUID(0, id), settlement), some(point));
    }
}
