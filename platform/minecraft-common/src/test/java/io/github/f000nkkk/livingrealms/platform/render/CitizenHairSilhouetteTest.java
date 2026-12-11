package io.github.f000nkkk.livingrealms.platform.render;

import java.util.EnumSet;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile.Sex;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile.Stage;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.platform.render.CitizenHairSilhouette.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

final class CitizenHairSilhouetteTest {
    @Test
    void allProfilesAndAllPackedSlotsReturnRealStyles() {
        var seen = EnumSet.noneOf(CitizenHairSilhouette.class);
        for (var sex : Sex.values()) for (var stage : Stage.values()) for (int slot = -1; slot <= 3; slot++) {
            for (int identity : new int[]{0, 512, -1, Integer.MIN_VALUE}) {
                var style = CitizenHairSilhouette.select(sex, stage, slot, identity);
                assertNotNull(style);
                if (stage == Stage.INFANT) assertEquals(CROP, style);
                seen.add(style);
            }
        }
        assertEquals(EnumSet.allOf(CitizenHairSilhouette.class), seen);
        assertEquals(CROP, CitizenHairSilhouette.unsynchronized(0));
        assertEquals(SIDE_PART, CitizenHairSilhouette.unsynchronized(1));
    }
}
