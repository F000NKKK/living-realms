package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.HashSet;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class MinecraftTransportSchedulerTest {
    @Test void berthVariantsCoverExactlyTwelveAdjacentStandingCells() {
        var endpoint = new BlockPoint(3, 64, -2);
        var cells = new HashSet<BlockPoint>();
        for (int i = 0; i < MinecraftTransportScheduler.BERTHS; i++) {
            var cell = MinecraftTransportScheduler.berth(endpoint, i).orElseThrow();
            assertTrue(cells.add(cell));
            assertEquals(1, Math.abs(cell.x() - endpoint.x()) + Math.abs(cell.z() - endpoint.z()));
            assertTrue(Math.abs(cell.y() - endpoint.y()) <= 1);
        }
        assertEquals(12, cells.size());
        assertEquals(144, MinecraftTransportScheduler.VARIANTS);
        assertThrows(IllegalArgumentException.class, () -> MinecraftTransportScheduler.berth(endpoint, 12));
    }

    @Test void berthCoordinatesNeverWrapAcrossTheWorld() {
        assertTrue(MinecraftTransportScheduler.berth(new BlockPoint(Integer.MAX_VALUE, 64, 0), 0).isEmpty());
        assertTrue(MinecraftTransportScheduler.berth(new BlockPoint(0, Integer.MIN_VALUE, 0), 4).isEmpty());
        assertTrue(MinecraftTransportScheduler.berth(new BlockPoint(0, 64, Integer.MIN_VALUE), 3).isEmpty());
        assertEquals(new BlockPoint(Integer.MAX_VALUE - 1, 64, 0),
                MinecraftTransportScheduler.berth(new BlockPoint(Integer.MAX_VALUE, 64, 0), 1).orElseThrow());
    }
}
