package io.github.f000nkkk.livingrealms.platform.render;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenVisualStyle.Layer;

/** Client presentation policy only: identity, silhouette and wardrobe never change with distance. */
public enum CitizenRenderDetail {
    FULL,
    MID,
    DISTANT;

    static final double FULL_DISTANCE_SQ = 24 * 24;
    static final double MID_DISTANCE_SQ = 40 * 40;

    public static CitizenRenderDetail forDistanceSquared(double distanceSquared) {
        if (!Double.isFinite(distanceSquared) || distanceSquared <= FULL_DISTANCE_SQ) {
            return FULL;
        }
        return distanceSquared <= MID_DISTANCE_SQ ? MID : DISTANT;
    }

    /** Only low-contrast or small facial decals are culled; large features remain visible. */
    public boolean draws(Layer layer) {
        return switch (layer) {
            case FACE, NOSE, LIPS, AGE_MARKS -> this == FULL;
            case EYEBROWS -> this != DISTANT;
            case SKIN, EYES, HAIR, SHIRT, TROUSERS, BOOTS, COAT, APRON, BEARD -> true;
        };
    }
}
