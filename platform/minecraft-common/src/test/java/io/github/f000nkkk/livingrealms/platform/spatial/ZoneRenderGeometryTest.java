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
                        0xffffd34d, 0x18ffd34d, 3)), geometry.boxes());
        var mutable = new ArrayList<>(geometry.boxes());
        var copied = new ZoneRenderGeometry(mutable);
        mutable.clear();
        assertEquals(geometry, copied);
        assertThrows(UnsupportedOperationException.class, () -> geometry.boxes().clear());
        assertTrue(ZoneRenderGeometry.from(new ZoneOverlay(List.of())).boxes().isEmpty());
    }

    @Test
    void selectionStyleIsIndependentOfPositionAndBounds() {
        var selection = new ZoneOverlay.Outline(ONE.bounds(), ZoneOverlay.SELECTION_COLOR);
        var geometry = ZoneRenderGeometry.from(new ZoneOverlay(List.of(selection, ONE, HUGE)));
        var preview = geometry.boxes().getFirst();
        var zone = geometry.boxes().get(1);
        assertEquals(0xffffd34d, preview.strokeArgb());
        assertEquals(0x18ffd34d, preview.fillArgb());
        assertEquals(3.0f, preview.strokeWidth());
        assertEquals(0xff55caff, zone.strokeArgb());
        assertEquals(0x2455caff, zone.fillArgb());
        assertEquals(2.0f, zone.strokeWidth());
        assertEquals(preview.minX(), zone.minX());
        assertEquals(preview.maxX(), zone.maxX());
        assertEquals(preview.strokeWidth(), geometry.boxes().getLast().strokeWidth());
    }

    @Test
    void targetStyleIsDistinctFromSelectionAndSemanticZones() {
        var target = new ZoneOverlay.Outline(ONE.bounds(), ZoneOverlay.TARGET_COLOR);
        var boxes = ZoneRenderGeometry.from(new ZoneOverlay(List.of(ONE, target, HUGE))).boxes();
        assertEquals(new ZoneRenderGeometry.Box(-1, 0, 3, 0, 1, 4,
                0xffffffff, 0x10ffffff, 4), boxes.get(1));
        assertEquals(2.0f, boxes.getFirst().strokeWidth());
        assertEquals(3.0f, boxes.getLast().strokeWidth());
    }

    @Test
    void partialFramesReuseMatchingBoxesAcrossReorderButNotStyleOrDimensionChanges() {
        var cache = new ClientZoneOverlay();
        cache.accept(new ZoneOverlayFrame(WORLD, OVERLAY));
        var original = cache.geometry();
        var changed = new ZoneOverlay.Outline(ONE.bounds(), ZoneOverlay.TARGET_COLOR);
        var next = new ZoneOverlay(List.of(HUGE, changed, ONE, HUGE));
        cache.accept(new ZoneOverlayFrame(WORLD, next));
        var updated = cache.geometry();
        assertNotSame(original, updated);
        assertEquals(ZoneRenderGeometry.from(next), updated);
        assertSame(original.boxes().get(1), updated.boxes().get(0));
        assertNotSame(original.boxes().get(0), updated.boxes().get(1));
        assertSame(original.boxes().get(0), updated.boxes().get(2));
        assertSame(original.boxes().get(1), updated.boxes().get(3));
        assertEquals(ZoneRenderGeometry.from(OVERLAY), original);

        var reduced = new ZoneOverlay(List.of(changed));
        cache.accept(new ZoneOverlayFrame(WORLD, reduced));
        assertSame(updated.boxes().get(1), cache.geometry().boxes().getFirst());
        var retained = cache.geometry();
        var other = new NamespacedId("minecraft", "the_nether");
        cache.accept(new ZoneOverlayFrame(other, reduced));
        assertEquals(retained, cache.geometry());
        assertNotSame(retained.boxes().getFirst(), cache.geometry().boxes().getFirst());
        cache.accept(new ZoneOverlayFrame(other, new ZoneOverlay(List.of())));
        assertTrue(cache.geometry().boxes().isEmpty());
        cache.accept(new ZoneOverlayFrame(other, reduced));
        assertEquals(retained, cache.geometry());
        assertNotSame(retained.boxes().getFirst(), cache.geometry().boxes().getFirst());
    }

    @Test
    void wrongDimensionPacketsNeverClearOrExtendTheLiveOverlay() {
        var cache = new ClientZoneOverlay();
        var other = new NamespacedId("minecraft", "the_nether");
        var live = new ZoneOverlayFrame(WORLD, OVERLAY);
        var stale = new ZoneOverlayFrame(other, new ZoneOverlay(List.of()));
        var empty = cache.geometry();
        assertTrue(!cache.acceptForDimension(stale, WORLD));
        assertSame(empty, cache.geometry());
        assertTrue(cache.acceptForDimension(live, WORLD));
        var admitted = cache.geometry();
        for (int i = 0; i < ClientZoneOverlay.TTL_TICKS - 1; i++) {
            cache.tick(WORLD, true);
            assertTrue(!cache.acceptForDimension(stale, WORLD));
            assertSame(admitted, cache.geometry());
        }
        cache.tick(WORLD, true);
        assertSame(empty, cache.geometry());
        assertTrue(cache.acceptForDimension(new ZoneOverlayFrame(other, stale.overlay(), 2), other));
        assertTrue(cache.geometry().boxes().isEmpty());
    }

    @Test
    void sequencedFramesRejectReplayAcrossExpirySuspensionAndWorldChange() {
        var cache = new ClientZoneOverlay();
        var world = new Object();
        cache.enterWorld(world);
        var newer = new ZoneOverlayFrame(WORLD, OVERLAY, 10);
        var older = new ZoneOverlayFrame(WORLD, new ZoneOverlay(List.of()), 9);
        assertTrue(cache.acceptForDimension(newer, WORLD));
        var geometry = cache.geometry();
        assertTrue(!cache.acceptForDimension(older, WORLD));
        assertTrue(!cache.acceptForDimension(newer, WORLD));
        assertSame(geometry, cache.geometry());
        assertTrue(cache.acceptForDimension(new ZoneOverlayFrame(WORLD, OVERLAY, 11), WORLD));
        assertSame(geometry, cache.geometry());
        for (int i = 0; i < ClientZoneOverlay.TTL_TICKS; i++) {
            cache.tick(WORLD, true);
            assertTrue(!cache.acceptForDimension(newer, WORLD));
        }
        assertTrue(cache.geometry().boxes().isEmpty());
        cache.suspend();
        cache.enterWorld(new Object());
        assertTrue(!cache.acceptForDimension(newer, WORLD));
        assertTrue(cache.acceptForDimension(new ZoneOverlayFrame(WORLD, OVERLAY, 12), WORLD));
        assertNotSame(geometry, cache.geometry());
        cache.clear();
        assertTrue(cache.acceptForDimension(new ZoneOverlayFrame(WORLD, OVERLAY, 1), WORLD));
    }

    @Test
    void worldIdentitySeparatesEqualDimensionSessionsAndExpiryKeepsLiveScope() {
        var cache = new ClientZoneOverlay();
        var firstWorld = new String("same-dimension");
        var secondWorld = new String("same-dimension");
        assertEquals(firstWorld, secondWorld);
        assertNotSame(firstWorld, secondWorld);
        assertThrows(NullPointerException.class, () -> cache.enterWorld(null));
        assertTrue(cache.enterWorld(firstWorld));
        var packet = new ZoneOverlayFrame(WORLD, OVERLAY);
        cache.accept(packet);
        var first = cache.geometry();
        assertTrue(!cache.enterWorld(firstWorld));
        assertSame(first, cache.geometry());
        assertTrue(cache.enterWorld(secondWorld));
        assertTrue(cache.geometry().boxes().isEmpty());
        assertTrue(cache.visible().outlines().isEmpty());
        cache.accept(packet);
        var second = cache.geometry();
        assertEquals(first, second);
        assertNotSame(first.boxes().getFirst(), second.boxes().getFirst());
        for (int i = 0; i < ClientZoneOverlay.TTL_TICKS; i++) {
            cache.tick(WORLD, true);
        }
        assertTrue(cache.geometry().boxes().isEmpty());
        assertTrue(!cache.enterWorld(secondWorld));
        cache.accept(packet);
        assertNotSame(second.boxes().getFirst(), cache.geometry().boxes().getFirst());
        cache.clear();
        assertTrue(cache.enterWorld(secondWorld));
        assertTrue(cache.geometry().boxes().isEmpty());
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
