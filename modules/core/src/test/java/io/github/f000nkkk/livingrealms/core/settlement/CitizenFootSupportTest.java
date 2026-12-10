package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport.Feet;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport.Sweep;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport.Surface.FULL_BLOCK_BELOW;
import static io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport.Surface.LOWER_SLAB_IN_CELL;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenFootSupportTest {

    @Test
    void exactFeetHeightDoesNotReplaceTheSavedCell() {
        var cell = new BlockPoint(-2, -60, 4);
        var flat = new CitizenFootSupport(cell, FULL_BLOCK_BELOW);
        var half = new CitizenFootSupport(cell, LOWER_SLAB_IN_CELL);
        assertEquals(cell, half.cell());
        assertEquals(new Feet(-1.5, -60D, 4.5), flat.feet());
        assertEquals(new Feet(-1.5, -59.5, 4.5), half.feet());
        assertEquals(new Feet(Integer.MAX_VALUE + 0.5, Integer.MIN_VALUE + 0.5, Integer.MIN_VALUE + 0.5),
                new CitizenFootSupport(new BlockPoint(Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE),
                        LOWER_SLAB_IN_CELL).feet());
    }

    @Test
    void liftsAtTheLowerEndAndReversesExactlyTheSameSpace() {
        var ground = new CitizenFootSupport(new BlockPoint(0, 64, 0), FULL_BLOCK_BELOW);
        var half = new CitizenFootSupport(new BlockPoint(1, 64, 0), LOWER_SLAB_IN_CELL);
        var landing = new CitizenFootSupport(new BlockPoint(2, 65, 0), FULL_BLOCK_BELOW);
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
        var start = new CitizenFootSupport(new BlockPoint(0, 64, 0), LOWER_SLAB_IN_CELL);
        var next = new CitizenFootSupport(new BlockPoint(0, 64, -1), LOWER_SLAB_IN_CELL);
        assertEquals(List.of(new Sweep(start.feet(), next.feet())),
                start.clearanceTo(next).ok().toOptional().orElseThrow());
        for (var point : List.of(new BlockPoint(0, 65, 0), new BlockPoint(1, 64, 1),
                new BlockPoint(2, 64, 0))) {
            var other = new CitizenFootSupport(point, FULL_BLOCK_BELOW);
            assertTrue(start.clearanceTo(other)
                    .isErrAnd(CitizenFootSupport.Failure.NOT_CARDINAL_NEIGHBORS::equals));
        }
        for (int height : new int[]{63, 66, Integer.MAX_VALUE, Integer.MIN_VALUE}) {
            var other = new CitizenFootSupport(new BlockPoint(1, height, 0), FULL_BLOCK_BELOW);
            assertTrue(start.clearanceTo(other)
                    .isErrAnd(CitizenFootSupport.Failure.HEIGHT_CHANGE_TOO_LARGE::equals));
        }
    }

    @Test
    void rehearsalNeedsEveryForwardAndReverseSweepAndStopsOnFailure() {
        var low = new CitizenFootSupport(new BlockPoint(0, 64, 0), FULL_BLOCK_BELOW);
        var high = new CitizenFootSupport(new BlockPoint(1, 64, 0), LOWER_SLAB_IN_CELL);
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
}
