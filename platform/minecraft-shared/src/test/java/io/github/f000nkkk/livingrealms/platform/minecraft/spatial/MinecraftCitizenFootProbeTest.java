package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport.Feet;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import net.minecraft.world.phys.shapes.Shapes;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftCitizenFootProbe.SOLE_RADIUS;
import static io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftCitizenFootProbe.coversContact;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class MinecraftCitizenFootProbeTest {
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

    private static Feet at(double x, double y, double z) {
        return new Feet(BLOCK.x() + x, BLOCK.y() + y, BLOCK.z() + z);
    }
}
