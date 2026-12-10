package io.github.f000nkkk.livingrealms.platform.render;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.platform.render.CitizenBlink.*;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenBlinkTest {
    @Test
    void zeroSeedClosesAndReopensOverFourTicksThenRepeats() {
        var sequence = List.of(HALF, CLOSED, CLOSED, HALF, OPEN);
        for (int tick = 0; tick < sequence.size(); tick++) {
            assertEquals(sequence.get(tick), at(tick, 0, MAX_DISTANCE_SQ));
            assertEquals(sequence.get(tick), at(tick + MIN_PERIOD_TICKS, 0, MAX_DISTANCE_SQ));
        }
    }

    @Test
    void differentIdentitiesUseDifferentSchedules() {
        var a = new ArrayList<CitizenBlink>();
        var b = new ArrayList<CitizenBlink>();
        for (int tick = 0; tick < 240; tick++) {
            a.add(at(tick, 0, 0));
            b.add(at(tick, 1, 0));
        }
        assertTrue(a.contains(CLOSED));
        assertTrue(b.contains(CLOSED));
        assertNotEquals(a, b);
    }

    @Test
    void invalidOrDistantViewNeverClosesEyes() {
        assertEquals(OPEN, at(-1, 0, 0));
        for (double distance : new double[]{-1, Double.NaN, Double.POSITIVE_INFINITY,
                Math.nextUp(MAX_DISTANCE_SQ)}) {
            assertEquals(OPEN, at(1, 0, distance));
        }
        int largeTick = Integer.MAX_VALUE;
        assertEquals(at(largeTick % MIN_PERIOD_TICKS, 0, 0), at(largeTick, 0, 0));
    }
}
