package io.github.f000nkkk.livingrealms.platform.render;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile.Sex;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile.Stage;

/** Render-only hairstyles. No flat fallback and no changes to persistent IDs. */
public enum CitizenHairSilhouette {
    CROP, SIDE_PART, TOPKNOT, WOLFCUT, PIXIE, BOB, LONG;

    public static CitizenHairSilhouette select(Sex sex, Stage stage, int decodedHairStyle, int identity) {
        if (stage == Stage.INFANT) return CROP;
        boolean alternate = ((identity >>> 9) & 1) != 0;
        if (sex == Sex.FEMALE) {
            return switch (decodedHairStyle) {
                case 1 -> alternate ? PIXIE : BOB;
                case 2 -> switch (stage) {
                    case CHILD -> BOB;
                    case ELDER -> alternate ? BOB : PIXIE;
                    default -> alternate ? WOLFCUT : LONG;
                };
                default -> PIXIE;
            };
        }
        if (stage == Stage.CHILD) return decodedHairStyle == 1 ? SIDE_PART : CROP;
        if (stage == Stage.ELDER) return decodedHairStyle == 1 ? SIDE_PART : CROP;
        return decodedHairStyle == 1 ? (alternate ? TOPKNOT : SIDE_PART) : (alternate ? WOLFCUT : CROP);
    }

    /** The entity can briefly lack its appearance data while it is being synchronized. */
    public static CitizenHairSilhouette unsynchronized(int identity) {
        return (identity & 1) == 0 ? CROP : SIDE_PART;
    }
}
