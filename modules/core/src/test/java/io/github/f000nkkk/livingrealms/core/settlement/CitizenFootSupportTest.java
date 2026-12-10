package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport.Feet;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport.Sweep;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenFootSupportTest {

    @Test
    void restoredFeetCannotBeMistakenForOffCenterOrDifferentHeightInSameCell() {
        var cell = new BlockPoint(-7, -60, 9);
        var flat = CitizenFootSupport.flatRest(cell);
        var raised = new CitizenFootSupport(cell, cell, 3.0 / 16).feet();
        assertTrue(flat.matches(-6.5, -60, 9.5));
        assertTrue(raised.matches(-6.5, -59.8125, 9.5));
        assertFalse(flat.matches(-6.25, -60, 9.5));
        assertFalse(flat.matches(-6.5, -60, 9.75));
        assertFalse(flat.matches(raised.x(), raised.y(), raised.z()));
        assertFalse(raised.matches(flat.x(), flat.y(), flat.z()));
        assertFalse(flat.matches(-6.5, Math.nextUp(-60.0), 9.5));
        assertFalse(flat.matches(Double.NaN, -60, 9.5));
    }

    @Test
    void exactFeetHeightDoesNotReplaceTheSavedCell() {
        var cell = new BlockPoint(-2, -60, 4);
        var flat = flat(cell);
        var half = raised(cell, 0.5);
        assertEquals(cell, half.cell());
        assertEquals(new Feet(-1.5, -60D, 4.5), flat.feet());
        assertEquals(new Feet(-1.5, -59.5, 4.5), half.feet());
        assertEquals(new Feet(Integer.MAX_VALUE + 0.5, Integer.MIN_VALUE + 0.5, Integer.MIN_VALUE + 0.5),
                raised(new BlockPoint(Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE), 0.5).feet());
    }

    @Test
    void liftsAtTheLowerEndAndReversesExactlyTheSameSpace() {
        var ground = flat(new BlockPoint(0, 64, 0));
        var half = raised(new BlockPoint(1, 64, 0), 0.5);
        var landing = flat(new BlockPoint(2, 65, 0));
        assertSweepPair(ground, half, new Feet(0.5, 64.5, 0.5));
        assertSweepPair(half, landing, new Feet(1.5, 65, 0.5));
    }

    private static void assertSweepPair(CitizenFootSupport low, CitizenFootSupport high, Feet raised) {
        assertEquals(List.of(new Sweep(low.feet(), raised), new Sweep(raised, high.feet())),
                low.clearanceTo(high).ok().toOptional().orElseThrow());
        assertEquals(List.of(new Sweep(high.feet(), raised), new Sweep(raised, low.feet())),
                high.clearanceTo(low).ok().toOptional().orElseThrow());
    }

    @Test
    void levelSweepIsSingleAndLargerOrNonCardinalMovesAreRejected() {
        var start = raised(new BlockPoint(0, 64, 0), 0.5);
        var next = raised(new BlockPoint(0, 64, -1), 0.5);
        assertEquals(List.of(new Sweep(start.feet(), next.feet())),
                start.clearanceTo(next).ok().toOptional().orElseThrow());
        for (var point : List.of(new BlockPoint(0, 65, 0), new BlockPoint(1, 64, 1),
                new BlockPoint(2, 64, 0))) {
            var other = flat(point);
            assertTrue(start.clearanceTo(other)
                    .isErrAnd(CitizenFootSupport.Failure.NOT_CARDINAL_NEIGHBORS::equals));
        }
        for (int height : new int[]{63, 66, Integer.MAX_VALUE, Integer.MIN_VALUE + 1}) {
            var other = flat(new BlockPoint(1, height, 0));
            assertTrue(start.clearanceTo(other)
                    .isErrAnd(CitizenFootSupport.Failure.HEIGHT_CHANGE_TOO_LARGE::equals));
        }
    }

    @Test
    void rehearsalNeedsEveryForwardAndReverseSweepAndStopsOnFailure() {
        var low = flat(new BlockPoint(0, 64, 0));
        var high = raised(new BlockPoint(1, 64, 0), 0.5);
        var seen = new ArrayList<Sweep>();
        assertTrue(CitizenFootSupport.canRehearse(low, high, seen::add));
        var forward = low.clearanceTo(high).ok().toOptional().orElseThrow();
        var backwards = high.clearanceTo(low).ok().toOptional().orElseThrow();
        assertEquals(List.of(forward.get(0), forward.get(1), backwards.get(0), backwards.get(1)), seen);
        for (int rejected = 1; rejected <= seen.size(); rejected++) {
            int stop = rejected;
            var checked = new AtomicInteger();
            assertFalse(CitizenFootSupport.canRehearse(low, high, sweep -> checked.incrementAndGet() != stop));
            assertEquals(stop, checked.get());
        }
        assertFalse(CitizenFootSupport.canRehearse(low, low, sweep -> fail("invalid edge performed a sweep")));
    }

    private static CitizenFootSupport flat(BlockPoint point) {
        return new CitizenFootSupport(point, new BlockPoint(point.x(), point.y() - 1, point.z()), 0);
    }

    private static CitizenFootSupport raised(BlockPoint point, double offset) {
        return new CitizenFootSupport(point, point, offset);
    }

    @Test
    void acceptsExactMeasuredFractionsAndStillRejectsTooLargeTransitions() {
        var cell = new BlockPoint(1, 64, 0);
        var lower = raised(cell, 3.0 / 16);
        assertEquals(64.1875, lower.feet().y());
        assertTrue(flat(new BlockPoint(0, 64, 0)).clearanceTo(lower).isOk());
        assertTrue(lower.clearanceTo(raised(new BlockPoint(2, 64, 0), 11.0 / 16)).isOk());
        assertTrue(lower.clearanceTo(raised(new BlockPoint(2, 64, 0), 12.0 / 16))
                .isErrAnd(CitizenFootSupport.Failure.HEIGHT_CHANGE_TOO_LARGE::equals));
        assertEquals(64.5, new CitizenFootSupport(cell, new BlockPoint(1, 63, 0), 0.5).feet().y());
        assertThrows(IllegalArgumentException.class, () -> raised(cell, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> raised(cell, 1));
        assertThrows(IllegalArgumentException.class, () -> raised(cell, -0.01));
        assertThrows(IllegalArgumentException.class,
                () -> new CitizenFootSupport(cell, new BlockPoint(2, 64, 0), 0));
        assertThrows(IllegalArgumentException.class,
                () -> new CitizenFootSupport(cell, new BlockPoint(1, 64, 1), 0));
        assertThrows(IllegalArgumentException.class,
                () -> new CitizenFootSupport(cell, new BlockPoint(1, 65, 0), 0));
        assertThrows(IllegalArgumentException.class,
                () -> new CitizenFootSupport(cell, new BlockPoint(1, 62, 0), 0));
        assertThrows(IllegalArgumentException.class, () -> raised(cell, Double.POSITIVE_INFINITY));
    }
}
