package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.EnumMap;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ShelterPlanTest {

    private static final BlockPoint ORIGIN = new BlockPoint(-12, 64, 20);
    private static final Cuboid PLOT = new Cuboid(ORIGIN, new BlockPoint(-2, 70, 30));

    @Test
    void allSupportedSizesHaveFloorRoofEntranceAndClearInterior() {
        for (int w = ShelterPlan.MIN_SIDE; w <= ShelterPlan.MAX_SIDE; w++) {
            for (int d = ShelterPlan.MIN_SIDE; d <= ShelterPlan.MAX_SIDE; d++) {
                for (int h = ShelterPlan.MIN_WALL_HEIGHT; h <= ShelterPlan.MAX_WALL_HEIGHT; h++) {
                    var plan = ShelterPlan.create(ORIGIN, w, d, h, PLOT).ok().toOptional().orElseThrow();
                    assertEquals(ORIGIN, plan.bounds().min());
                    assertEquals(new BlockPoint(ORIGIN.x() + w - 1, ORIGIN.y() + h + 1, ORIGIN.z() + d - 1),
                            plan.bounds().max());
                    assertEquals(w * d * (h + 2), plan.cellCount());
                    var counts = new EnumMap<ShelterPlan.Role, Integer>(ShelterPlan.Role.class);
                    for (int y = 0; y <= h + 1; y++) {
                        for (int z = 0; z < d; z++) {
                            for (int x = 0; x < w; x++) {
                                int i = (y * d + z) * w + x;
                                assertEquals(new BlockPoint(ORIGIN.x() + x, ORIGIN.y() + y, ORIGIN.z() + z),
                                        plan.positionAt(i));
                                var role = plan.roleAt(i);
                                assertEquals(counts.getOrDefault(role, 0).intValue(), plan.roleOrdinalAt(i));
                                counts.merge(role, 1, Integer::sum);
                                if (y == 0) assertEquals(ShelterPlan.Role.FLOOR, role);
                                else if (y == h + 1) assertEquals(ShelterPlan.Role.ROOF, role);
                                else if (z == 0 && x == w / 2 && y <= 2) assertEquals(ShelterPlan.Role.ENTRANCE, role);
                                else if (x == 0 || z == 0 || x == w - 1 || z == d - 1)
                                    assertEquals(ShelterPlan.Role.WALL, role);
                                else assertEquals(ShelterPlan.Role.CLEARANCE, role);
                            }
                        }
                    }
                    assertEquals(w * d, counts.get(ShelterPlan.Role.FLOOR).intValue());
                    assertEquals(w * d, counts.get(ShelterPlan.Role.ROOF).intValue());
                    assertEquals(2, counts.get(ShelterPlan.Role.ENTRANCE).intValue());
                    assertEquals((2 * w + 2 * d - 4) * h - 2, counts.get(ShelterPlan.Role.WALL).intValue());
                    assertEquals((w - 2) * (d - 2) * h, counts.get(ShelterPlan.Role.CLEARANCE).intValue());
                }
            }
        }
    }

    @Test
    void invalidSizesAndEachPlotFaceRejectWithoutOverflow() {
        for (int[] size : new int[][]{{4,5,3},{12,5,3},{5,4,3},{5,12,3},{5,5,2},{5,5,6}}) {
            assertEquals(ShelterPlan.Failure.INVALID_SIZE,
                    ShelterPlan.create(ORIGIN, size[0], size[1], size[2], PLOT).err().toOptional().orElseThrow());
        }
        for (var origin : java.util.List.of(new BlockPoint(-13,64,20), new BlockPoint(-12,63,20),
                new BlockPoint(-12,64,19), new BlockPoint(-5,64,20), new BlockPoint(-12,67,20),
                new BlockPoint(-12,64,27))) {
            assertEquals(ShelterPlan.Failure.OUTSIDE_PLOT,
                    ShelterPlan.create(origin,5,5,3,PLOT).err().toOptional().orElseThrow());
        }
        var high = new BlockPoint(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
        var world = new Cuboid(new BlockPoint(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE), high);
        assertEquals(ShelterPlan.Failure.OUTSIDE_PLOT,
                ShelterPlan.create(high,5,5,3,world).err().toOptional().orElseThrow());
        var edge = new BlockPoint(high.x()-4,high.y()-4,high.z()-4);
        var plan = ShelterPlan.create(edge,5,5,3,world).ok().toOptional().orElseThrow();
        assertEquals(high, plan.positionAt(plan.cellCount()-1));
        assertEquals(ShelterPlan.Role.ROOF, plan.roleAt(plan.cellCount()-1));
        assertThrows(IndexOutOfBoundsException.class, () -> plan.roleAt(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> plan.roleOrdinalAt(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> plan.roleAt(plan.cellCount()));
        assertThrows(IndexOutOfBoundsException.class, () -> plan.positionAt(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> plan.positionAt(plan.cellCount()));
        assertThrows(NullPointerException.class, () -> ShelterPlan.create(null,5,5,3,PLOT));
        assertThrows(NullPointerException.class, () -> ShelterPlan.create(ORIGIN,5,5,3,null));
    }
}
