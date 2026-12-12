package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlan;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class StarterShelterBlueprintTest {

    @Test
    void referenceAndTranslatedSitesHaveTheSameExactRequirement() {
        var origin = new BlockPoint(-120, 25, 30);
        int side = StarterShelterBlueprint.SIDE;
        int height = StarterShelterBlueprint.WALL_HEIGHT;
        var bounds = new Cuboid(origin, new BlockPoint(origin.x() + side - 1,
                origin.y() + height + 1, origin.z() + side - 1));
        var site = ShelterPlan.create(origin, side, side, height, bounds).ok().toOptional().orElseThrow();
        for (var plan : new ShelterPlan[]{StarterShelterBlueprint.reference(), site}) {
            assertEquals(96, StarterShelterBlueprint.solidCount(plan));
            var model = StarterShelterBlueprint.materialize(plan).ok().toOptional().orElseThrow();
            int solid = 0;
            int empty = 0;
            for (int ordinal = 0; ordinal < plan.cellCount(); ordinal++) {
                var cell = model.cellAt(ordinal);
                if (cell.block().isNone()) {
                    empty++;
                } else {
                    assertEquals(StarterShelterBlueprint.MATERIAL, cell.block().toOptional().orElseThrow());
                    solid++;
                }
            }
            assertEquals(96, solid);
            assertEquals(29, empty);
        }
    }
}
