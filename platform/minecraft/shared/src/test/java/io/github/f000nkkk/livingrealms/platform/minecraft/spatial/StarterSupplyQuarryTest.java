package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.HashSet;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StarterSupplyQuarryTest {
    private static final Cuboid TERRITORY = box(-25, 50, -10, 4, 90, 15);
    private static final Cuboid HOUSE = box(-16, 63, 2, -13, 69, 6);
    private static final BlockPoint DEPOT = new BlockPoint(-15, 64, 1);
    private static final BlockPoint MARKER = new BlockPoint(-15, 64, 8);
    private static final BlockPoint REFUGE = new BlockPoint(-15, 65, 9);

    @Test
    void bodyAndFoundationsAreNeverPartOfAnApprovedQuarry() {
        assertTrue(allowed(box(-9, 62, 1, -6, 65, 4)));
        assertFalse(allowed(box(-16, 53, 2, -13, 60, 6)));
        assertFalse(allowed(box(-15, 59, 1, -14, 63, 1)));
        assertFalse(allowed(box(-15, 59, 8, -14, 63, 8)));
        assertFalse(allowed(box(-15, 59, 9, -14, 63, 9)));
        assertFalse(allowed(box(-17, 62, 1, -16, 63, 4)), "negative chunk boundary");
        assertFalse(allowed(box(-9, 91, 1, -6, 91, 4)), "outside territory");
        assertFalse(allowed(box(-9, 50, 1, -6, 62, 4)), "bounded scan volume");
        assertThrows(IllegalArgumentException.class, () -> new StarterSupplyQuarry(box(-9, 50, 1, -6, 62, 4)));
    }

    @Test
    void slicesDiscoveryAndContinuesFromNextCandidateAfterARefusedRoute() {
        var area = box(-9, 62, 1, -6, 64, 4);
        var quarry = new StarterSupplyQuarry(area);
        var examined = new ArrayList<BlockPoint>();
        assertNull(quarry.next(point -> { examined.add(point); return false; }));
        assertEquals(8, examined.size());
        assertTrue(examined.stream().allMatch(point -> point.y() == 64 && area.contains(point)));
        var onlyClear = new BlockPoint(-9, 64, 3);
        assertEquals(onlyClear, quarry.next(point -> { examined.add(point); return point.equals(onlyClear); }));
        assertEquals(new BlockPoint(-8, 64, 3), quarry.next(_ -> true));
        assertEquals(examined.size(), new HashSet<>(examined).size());
        var one = new StarterSupplyQuarry(Cuboid.between(REFUGE, REFUGE));
        assertEquals(REFUGE, one.next(_ -> true));
        assertNull(one.next(_ -> false));
    }

    private static boolean allowed(Cuboid area) {
        return StarterSupplyQuarry.allows(area, TERRITORY, HOUSE, DEPOT, MARKER, REFUGE);
    }

    private static Cuboid box(int x1, int y1, int z1, int x2, int y2, int z2) {
        return new Cuboid(new BlockPoint(x1, y1, z1), new BlockPoint(x2, y2, z2));
    }
}
