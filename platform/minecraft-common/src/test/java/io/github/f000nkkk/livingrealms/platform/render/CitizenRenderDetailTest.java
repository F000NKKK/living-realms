package io.github.f000nkkk.livingrealms.platform.render;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenVisualStyle.Layer;
import java.util.EnumSet;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.platform.render.CitizenRenderDetail.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class CitizenRenderDetailTest {
    @Test
    void exactThresholdsAndInvalidDistancesKeepSafeDetail() {
        for (double distance : new double[] {Double.NaN, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY, -1, 0, FULL_DISTANCE_SQ}) {
            assertEquals(FULL, forDistanceSquared(distance));
        }
        assertEquals(MID, forDistanceSquared(Math.nextUp(FULL_DISTANCE_SQ)));
        assertEquals(MID, forDistanceSquared(MID_DISTANCE_SQ));
        assertEquals(DISTANT, forDistanceSquared(Math.nextUp(MID_DISTANCE_SQ)));
    }

    @Test
    void retainEyesHairClothingAndBeardAtEveryDistance() {
        var distant = EnumSet.of(Layer.SKIN, Layer.EYES, Layer.HAIR, Layer.SHIRT, Layer.TROUSERS, Layer.BOOTS,
                Layer.COAT, Layer.APRON, Layer.BEARD);
        var middle = EnumSet.copyOf(distant);
        middle.add(Layer.EYEBROWS);
        for (var layer : Layer.values()) {
            assertEquals(true, FULL.draws(layer), () -> layer.name());
            assertEquals(middle.contains(layer), MID.draws(layer), () -> layer.name());
            assertEquals(distant.contains(layer), DISTANT.draws(layer), () -> layer.name());
        }
    }
}
