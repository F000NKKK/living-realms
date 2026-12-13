package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScaffoldRetreatCorridorTest {
    @Test
    void leavesTheNativeTestDeckThroughTheShaftThenWalksToRefuge() {
        var deck = new BlockPoint(3, 91, 3);
        var rung = new BlockPoint(3, 90, 3);
        var refuge = new BlockPoint(1, 90, 3);
        assertEquals(List.of(deck, rung, new BlockPoint(2, 90, 3), refuge),
                ScaffoldRetreatCorridor.via(deck, rung, refuge, true));
    }

    @Test
    void joinsAShaftAndCanChangeHorizontalAxisOrder() {
        var start = new BlockPoint(-2, 66, 4);
        var column = new BlockPoint(-4, 63, 5);
        var refuge = new BlockPoint(-5, 64, 3);
        var x = ScaffoldRetreatCorridor.via(start, column, refuge, true);
        var z = ScaffoldRetreatCorridor.via(start, column, refuge, false);
        assertEquals(new BlockPoint(-3, 66, 4), x.get(1));
        assertEquals(new BlockPoint(-2, 66, 5), z.get(1));
        assertTrue(x.contains(new BlockPoint(-4, 65, 5)));
        assertEquals(refuge, x.getLast());
        assertEquals(refuge, z.getLast());
        assertTrue(ScaffoldRetreatCorridor.via(start, column, new BlockPoint(Integer.MAX_VALUE, 64, 3),
                false).isEmpty());
    }
}
