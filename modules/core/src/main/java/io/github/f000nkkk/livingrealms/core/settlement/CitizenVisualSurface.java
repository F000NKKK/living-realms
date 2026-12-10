package io.github.f000nkkk.livingrealms.core.settlement;

import static java.util.Objects.requireNonNull;

/** Body regions actually occupied by each authored UV layer.
 * Rendering adapters may omit every other surface without changing the visual key. */
public enum CitizenVisualSurface {
    HEAD(1), TORSO(2), ARMS(4), LEGS(8);

    private final int bit;

    CitizenVisualSurface(int bit) {
        this.bit = bit;
    }

    private static final int ALL = HEAD.bit | TORSO.bit | ARMS.bit | LEGS.bit;

    public static boolean visible(CitizenVisualStyle.Layer layer, CitizenVisualSurface surface) {
        requireNonNull(surface);
        int mask = switch (requireNonNull(layer)) {
            case SKIN -> ALL;
            case EYES, FACE, NOSE, EYEBROWS, LIPS, HAIR, AGE_MARKS, BEARD -> HEAD.bit;
            case SHIRT, COAT -> TORSO.bit | ARMS.bit;
            case APRON -> TORSO.bit;
            case TROUSERS, BOOTS -> LEGS.bit;
        };
        return (mask & surface.bit) != 0;
    }
}
