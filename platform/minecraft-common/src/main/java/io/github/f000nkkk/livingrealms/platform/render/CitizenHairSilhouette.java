package io.github.f000nkkk.livingrealms.platform.render;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile.Sex;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile.Stage;

/** Interprets existing visual slots for adult female models without changing the saved data. */
public enum CitizenHairSilhouette {
    ORIGINAL, BOB, LONG;

    public static CitizenHairSilhouette select(Sex sex, Stage stage, int decodedHairStyle) {
        if (sex != Sex.FEMALE || stage != Stage.ADULT) return ORIGINAL;
        return switch (decodedHairStyle) {
            case 1 -> BOB;
            case 2 -> LONG;
            default -> ORIGINAL;
        };
    }
}
