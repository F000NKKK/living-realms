package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StarterBuildStallTest {
    @Test
    void leavesTimeForTemporaryObstructionButCannotRetryForever() {
        var stall = new StarterBuildStall();
        for (int attempt = 1; attempt < StarterBuildStall.MAX_ATTEMPTS; attempt++) {
            assertFalse(stall.exhausted(), "premature halt at " + attempt);
        }
        assertTrue(stall.exhausted());
        assertTrue(stall.exhausted());
    }

    @Test
    void actualProgressGrantsTheNextPlacementAFreshWindow() {
        var stall = new StarterBuildStall();
        for (int leg = 0; leg < 3; leg++) {
            for (int attempt = 1; attempt < StarterBuildStall.MAX_ATTEMPTS; attempt++) {
                assertFalse(stall.exhausted());
            }
            stall.progressed();
        }
        for (int attempt = 1; attempt < StarterBuildStall.MAX_ATTEMPTS; attempt++) {
            assertFalse(stall.exhausted());
        }
        assertTrue(stall.exhausted());
    }
}
