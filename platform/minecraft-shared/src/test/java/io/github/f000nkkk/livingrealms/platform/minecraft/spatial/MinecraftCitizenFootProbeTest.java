package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport.Feet;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBodyShape;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import net.minecraft.world.phys.shapes.Shapes;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftCitizenFootProbe.SOLE_RADIUS;
import static io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftCitizenFootProbe.coversContact;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class MinecraftCitizenFootProbeTest {
    private static final CitizenBodyShape.StandingBoots ADULT = CitizenBodyShape.NEUTRAL.standingBoots(1);
    private static final BlockPoint BLOCK = new BlockPoint(-2, 64, 3);

    @Test
    void checksTheEntireSoleOnSlabsTrapdoorsAndPartialTreads() {
        for (double height : new double[]{0.5, 3.0 / 16}) {
            var surface = Shapes.box(0, 0, 0, 1, height, 1);
            assertTrue(coversContact(surface, BLOCK, at(.16, height, .62), SOLE_RADIUS));
            assertFalse(coversContact(surface, BLOCK, at(.16, height + 1.0 / 16, .62), SOLE_RADIUS));
        }

        var upperTread = Shapes.or(Shapes.box(0, 0, 0, 1, .5, 1), Shapes.box(.5, .5, 0, 1, 1, 1));
        assertTrue(coversContact(upperTread, BLOCK, at(.66, 1, .62), SOLE_RADIUS));
        assertFalse(coversContact(upperTread, BLOCK, at(.53, 1, .62), SOLE_RADIUS));
        assertTrue(coversContact(upperTread, BLOCK, at(.16, .5, .62), SOLE_RADIUS));
    }

    @Test
    void offCentreApproachRespectsEntrySideAndNativeBodyClearance() {
        var tread = Shapes.or(Shapes.box(0, 0, 0, 1, .5, 1), Shapes.box(.5, .5, 0, 1, 1, 1));
        var result = MinecraftCitizenFootProbe.approachLanding(tread, BLOCK, 1, 0, ADULT,
                feet -> feet.x() + .28 <= BLOCK.x() + .5);
        assertTrue(result.isSomeAnd(at(.1875, .5, .5)::equals));
        assertTrue(MinecraftCitizenFootProbe.approachLanding(tread, BLOCK, -1, 0, ADULT,
                ignored -> true).isNone());
        assertTrue(MinecraftCitizenFootProbe.approachLanding(tread, BLOCK, 1, 0, ADULT,
                ignored -> false).isNone());
        assertTrue(MinecraftCitizenFootProbe.approachLanding(tread, BLOCK, 1, 1, ADULT,
                ignored -> true).isNone());
    }

    @Test
    void offCentreApproachChecksNorthSouthNotJustEastWest() {
        var tread = Shapes.or(Shapes.box(0, 0, 0, 1, .5, 1), Shapes.box(0, .5, .5, 1, 1, 1));
        var result = MinecraftCitizenFootProbe.approachLanding(tread, BLOCK, 0, 1, ADULT,
                feet -> feet.z() + .28 <= BLOCK.z() + .5);
        assertTrue(result.isSomeAnd(at(.5, .5, .1875)::equals));
        assertTrue(MinecraftCitizenFootProbe.approachLanding(tread, BLOCK, 0, -1, ADULT,
                ignored -> true).isNone());
    }

    @Test
    void narrowTreadCanCoverTheOldPointProbeWithoutCoveringBothBoots() {
        var narrow = Shapes.box(0, 0, .35, .5, .5, .65);
        assertTrue(coversContact(narrow, BLOCK, at(.1875, .5, .5), SOLE_RADIUS));
        assertTrue(MinecraftCitizenFootProbe.approachLanding(narrow, BLOCK, 1, 0, ADULT,
                ignored -> true).isNone());
        var smaller = CitizenBodyShape.NEUTRAL.standingBoots(.5F);
        assertTrue(MinecraftCitizenFootProbe.approachLanding(narrow, BLOCK, 1, 0, smaller,
                ignored -> true).isSome());
    }

    @Test
    void secondBootCannotBridgeASplitTread() {
        var split = Shapes.or(Shapes.box(0, 0, 0, .5, .5, .65), Shapes.box(0, 0, .70, .5, .5, 1));
        assertTrue(coversContact(split, BLOCK, at(.1875, .5, .5), SOLE_RADIUS));
        assertTrue(MinecraftCitizenFootProbe.approachLanding(split, BLOCK, 1, 0, ADULT,
                ignored -> true).isNone());
    }

    private static Feet at(double x, double y, double z) {
        return new Feet(BLOCK.x() + x, BLOCK.y() + y, BLOCK.z() + z);
    }
}
