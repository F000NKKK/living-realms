package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ZoneRenderGeometryTest {

    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final ZoneOverlay.Outline ONE = new ZoneOverlay.Outline(
            new Cuboid(new BlockPoint(-1, 0, 3), new BlockPoint(-1, 0, 3)), 0x55caff);
    private static final ZoneOverlay.Outline HUGE = new ZoneOverlay.Outline(
            new Cuboid(new BlockPoint(Integer.MIN_VALUE, -64, -3),
                    new BlockPoint(Integer.MAX_VALUE, 319, 3)), 0xffd34d);
    private static final ZoneOverlay OVERLAY = new ZoneOverlay(List.of(ONE, HUGE));

    @Test
    void exactOuterFacesAndArgbWithoutOverflow() {
        var geometry = ZoneRenderGeometry.from(OVERLAY);
        assertEquals(List.of(
                new ZoneRenderGeometry.Box(-1, 0, 3, 0, 1, 4, 0xff55caff, 0x2455caff, 2),
                new ZoneRenderGeometry.Box(Integer.MIN_VALUE, -64, -3, 2147483648.0, 320, 4,
                        0xffffd34d, 0x24ffd34d, 2)), geometry.boxes());
        var mutable = new ArrayList<>(geometry.boxes());
        var copied = new ZoneRenderGeometry(mutable);
        mutable.clear();
        assertEquals(geometry, copied);
        assertThrows(UnsupportedOperationException.class, () -> geometry.boxes().clear());
        assertTrue(ZoneRenderGeometry.from(new ZoneOverlay(List.of())).boxes().isEmpty());
    }

    @Test
    void identicalFramesReuseRenderGeometryButResetExpiry() {
        var cache = new ClientZoneOverlay();
        var empty = cache.geometry();
        assertTrue(empty.boxes().isEmpty());
        cache.accept(new ZoneOverlayFrame(WORLD, OVERLAY));
        var first = cache.geometry();
        assertNotSame(empty, first);
        for (int i = 0; i < ClientZoneOverlay.TTL_TICKS - 1; i++) {
            cache.tick(WORLD, true);
            assertSame(first, cache.geometry());
        }
        cache.accept(new ZoneOverlayFrame(WORLD, new ZoneOverlay(List.of(ONE, HUGE))));
        assertSame(first, cache.geometry());
        cache.tick(WORLD, true);
        assertSame(first, cache.geometry());
        var other = new NamespacedId("minecraft", "the_nether");
        cache.accept(new ZoneOverlayFrame(other, OVERLAY));
        assertNotSame(first, cache.geometry());
        var second = cache.geometry();
        cache.accept(new ZoneOverlayFrame(other, new ZoneOverlay(List.of(ONE))));
        assertNotSame(second, cache.geometry());
        assertEquals(1, cache.geometry().boxes().size());
        cache.tick(WORLD, true);
        assertSame(empty, cache.geometry());
        cache.accept(new ZoneOverlayFrame(WORLD, OVERLAY));
        cache.clear();
        assertSame(empty, cache.geometry());
    }
}
