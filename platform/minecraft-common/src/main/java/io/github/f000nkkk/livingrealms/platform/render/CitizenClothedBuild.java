package io.github.f000nkkk.livingrealms.platform.render;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile.Sex;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile.Stage;

/** Render-only adult garment silhouettes. Values are in vanilla model pixels. */
public enum CitizenClothedBuild {
    ORIGINAL(0), SLIM_A(0.18F), SLIM_B(0.29F), SLIM_C(0.40F);

    public static final float TORSO_WIDTH = 0.90F;
    // Arms meet the torso at rest: 5 * ARM_PIVOT - ARM_WIDTH == 4 * TORSO_WIDTH.
    public static final float ARM_WIDTH = 0.80F;
    public static final float ARM_PIVOT = (4 * TORSO_WIDTH + ARM_WIDTH) / 5;
    private static final CitizenClothedBuild[] SLIM = {SLIM_A, SLIM_B, SLIM_C};

    private final float peak;

    CitizenClothedBuild(float peak) {
        this.peak = peak;
    }

    /** Stable across outfit changes, recreation and checkpoint reload without saved appearance fields. */
    public static CitizenClothedBuild select(Sex sex, Stage stage, int identityHash) {
        if (sex != Sex.FEMALE || stage != Stage.ADULT) return ORIGINAL;
        int choice = Integer.rotateRight(identityHash * 0x9E3779B9, 15);
        choice ^= choice >>> 16;
        return SLIM[Math.floorMod(choice, SLIM.length)];
    }

    /** Upper front garment contour; returns to the exact original profile at waist and collar. */
    public float frontOffset(float y) {
        if (y <= 0 || y >= 9) return 0;
        if (y <= 3) return peak * (y / 3);
        if (y <= 6) return peak * (1 - 0.45F * ((y - 3) / 3));
        return peak * (0.55F * ((9 - y) / 3));
    }
}
