package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.EnumSet;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.settlement.CitizenVisualSurface.*;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenVisualSurfaceTest {
    @Test
    void everyLayerUsesOnlyItsAuthoredBodyRegions() {
        for (var layer : CitizenVisualStyle.Layer.values()) {
            var expected = switch (layer) {
                case SKIN -> EnumSet.allOf(CitizenVisualSurface.class);
                case EYES, FACE, NOSE, EYEBROWS, LIPS, HAIR, AGE_MARKS, BEARD -> EnumSet.of(HEAD);
                case SHIRT, COAT -> EnumSet.of(TORSO, ARMS);
                case APRON -> EnumSet.of(TORSO);
                case TROUSERS, BOOTS -> EnumSet.of(LEGS);
            };
            for (var surface : CitizenVisualSurface.values()) {
                assertEquals(expected.contains(surface), visible(layer, surface));
            }
        }
        assertThrows(NullPointerException.class, () -> visible(null, HEAD));
        assertThrows(NullPointerException.class, () -> visible(CitizenVisualStyle.Layer.SKIN, null));
    }
}
