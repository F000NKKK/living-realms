package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class WandCoordinateLimitsTest {
    private static Cuboid bounds(int x, int y, int z, int x2, int y2, int z2) {
        return Cuboid.between(new BlockPoint(x, y, z), new BlockPoint(x2, y2, z2));
    }

    @Test
    void diagnosticDistinguishesLimitsWithStablePrecedence() {
        int limit = WandCoordinateLimits.WORLD_LIMIT;
        assertEquals(WandCoordinateLimits.Admission.HORIZONTAL, WandCoordinateLimits.check(
                bounds(-limit-1, -100, 0, 0, 500, 0), -64, 319));
        assertEquals(WandCoordinateLimits.Admission.HEIGHT, WandCoordinateLimits.check(
                bounds(0, -65, 0, 256, 319, 255), -64, 319));
        assertEquals(WandCoordinateLimits.Admission.VOLUME, WandCoordinateLimits.check(
                bounds(0, 0, 0, 256, 255, 255), -64, 319));
        assertEquals(WandCoordinateLimits.Admission.VALID, WandCoordinateLimits.check(
                bounds(0, 0, 0, 255, 255, 255), -64, 319));
    }

    @Test
    void validatesEveryDimensionFaceAndInclusiveVolume() {
        int limit = WandCoordinateLimits.WORLD_LIMIT;
        assertTrue(WandCoordinateLimits.allows(bounds(-limit, -64, -limit, -limit, -64, -limit), -64, 319));
        assertTrue(WandCoordinateLimits.allows(bounds(limit, 319, limit, limit, 319, limit), -64, 319));
        assertFalse(WandCoordinateLimits.allows(bounds(-limit-1, 0, 0, 0, 0, 0), -64, 319));
        assertFalse(WandCoordinateLimits.allows(bounds(0, 0, 0, limit+1, 0, 0), -64, 319));
        assertFalse(WandCoordinateLimits.allows(bounds(0, 0, -limit-1, 0, 0, 0), -64, 319));
        assertFalse(WandCoordinateLimits.allows(bounds(0, 0, 0, 0, 0, limit+1), -64, 319));
        assertFalse(WandCoordinateLimits.allows(bounds(0, -65, 0, 0, 0, 0), -64, 319));
        assertFalse(WandCoordinateLimits.allows(bounds(0, 0, 0, 0, 320, 0), -64, 319));
        assertTrue(WandCoordinateLimits.allows(bounds(0, 0, 0, 255, 255, 255), -64, 319));
        assertFalse(WandCoordinateLimits.allows(bounds(0, 0, 0, 256, 255, 255), -64, 319));
        assertFalse(WandCoordinateLimits.allows(bounds(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE,
                Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE), -64, 319));
    }
}
