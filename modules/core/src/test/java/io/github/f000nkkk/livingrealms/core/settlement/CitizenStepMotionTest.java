package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenStepMotionTest {

    @Test
    void horizontalSamplesAreExactMonotoneAndIndependentOfCallOrder() {
        var start = new BlockPoint(-4, 64, 9);
        for (var end : List.of(new BlockPoint(-3, 64, 9), new BlockPoint(-5, 64, 9),
                new BlockPoint(-4, 64, 10), new BlockPoint(-4, 64, 8))) {
            var motion = CitizenStepMotion.between(start, end).ok().toOptional().orElseThrow();
            assertEquals(start, motion.start());
            assertEquals(end, motion.end());
            for (int tick = CitizenStepMotion.TICKS; tick >= 0; tick--) {
                var sample = motion.sample(tick).ok().toOptional().orElseThrow();
                assertEquals(start.x() + 0.5 + (end.x() - start.x()) * tick / 8.0, sample.x());
                assertEquals(64.0, sample.y());
                assertEquals(start.z() + 0.5 + (end.z() - start.z()) * tick / 8.0, sample.z());
                assertEquals(tick == CitizenStepMotion.TICKS, sample.arrived());
            }
            assertTrue(motion.sample(-1).isErrAnd(CitizenStepMotion.Failure.INVALID_TICK::equals));
            assertTrue(motion.sample(CitizenStepMotion.TICKS + 1).isErrAnd(CitizenStepMotion.Failure.INVALID_TICK::equals));
        }
    }

    @Test
    void rejectsUnsupportedStepsAndDoesNotWrapIntegerCoordinates() {
        var start = new BlockPoint(Integer.MAX_VALUE, 64, Integer.MIN_VALUE);
        var end = new BlockPoint(Integer.MAX_VALUE - 1, 64, Integer.MIN_VALUE);
        var motion = CitizenStepMotion.between(start, end).ok().toOptional().orElseThrow();
        assertEquals(Integer.MAX_VALUE + 0.5, motion.sample(0).ok().toOptional().orElseThrow().x());
        assertEquals(Integer.MAX_VALUE - 0.5, motion.sample(CitizenStepMotion.TICKS).ok().toOptional().orElseThrow().x());
        for (var invalid : List.of(start, new BlockPoint(start.x(), 65, start.z()),
                new BlockPoint(start.x() - 1, 64, start.z() + 1),
                new BlockPoint(Integer.MIN_VALUE, 64, start.z()))) {
            assertTrue(CitizenStepMotion.between(start, invalid).isErrAnd(CitizenStepMotion.Failure.INVALID_STEP::equals));
        }
        assertThrows(NullPointerException.class, () -> CitizenStepMotion.between(null, end));
        assertThrows(NullPointerException.class, () -> CitizenStepMotion.between(start, null));
    }
}
