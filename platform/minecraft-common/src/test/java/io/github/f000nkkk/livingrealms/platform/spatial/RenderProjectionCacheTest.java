package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RenderProjectionCacheTest {

    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId OTHER = new NamespacedId("minecraft", "the_nether");
    private static final Cuboid BOUNDS = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(1, 1, 1));
    private static final ZoneOverlay.Outline FIRST = new ZoneOverlay.Outline(BOUNDS, ZoneOverlay.SELECTION_COLOR);
    private static final ZoneOverlay.Outline SECOND = new ZoneOverlay.Outline(BOUNDS, ZoneOverlay.TARGET_COLOR);

    private record NativeValue(ZoneRenderGeometry.Box box) {}

    private static ZoneOverlayFrame frame(NamespacedId dimension, ZoneOverlay.Outline... outlines) {
        return new ZoneOverlayFrame(dimension, new ZoneOverlay(List.of(outlines)));
    }

    @Test
    void reusesOnlyLiveIdentitiesAndPreservesOrderDuplicatesAndWorldIsolation() {
        var calls = new AtomicInteger();
        var cache = new RenderProjectionCache<NativeValue>(box -> {
            calls.incrementAndGet();
            return new NativeValue(box);
        });
        var client = new ClientZoneOverlay();
        client.accept(frame(WORLD, FIRST, SECOND));
        var original = cache.prepare(client.geometry());
        assertEquals(2, calls.get());
        assertSame(original, cache.prepare(client.geometry()));
        client.accept(frame(WORLD, SECOND, FIRST, SECOND));
        var reordered = cache.prepare(client.geometry());
        assertEquals(2, calls.get());
        assertEquals(List.of(original.get(1), original.get(0), original.get(1)), reordered);
        assertSame(original.get(1), reordered.get(0));
        assertSame(original.get(0), reordered.get(1));
        assertSame(original.get(1), reordered.get(2));
        client.accept(frame(WORLD, SECOND));
        var reduced = cache.prepare(client.geometry());
        assertSame(original.get(1), reduced.getFirst());
        client.accept(frame(WORLD, FIRST, SECOND));
        var restored = cache.prepare(client.geometry());
        assertEquals(3, calls.get());
        assertNotSame(original.getFirst(), restored.getFirst());
        assertSame(original.get(1), restored.get(1));
        client.accept(frame(OTHER, FIRST, SECOND));
        var transferred = cache.prepare(client.geometry());
        assertEquals(5, calls.get());
        assertEquals(restored, transferred);
        assertNotSame(restored.get(0), transferred.get(0));
        assertNotSame(restored.get(1), transferred.get(1));
        assertThrows(UnsupportedOperationException.class, original::clear);
        assertEquals(2, original.size());
        cache.clear();
        assertNotSame(transferred.getFirst(), cache.prepare(client.geometry()).getFirst());
        assertEquals(7, calls.get());
        client.clear();
        var empty = cache.prepare(client.geometry());
        assertTrue(empty.isEmpty());
        assertSame(empty, cache.prepare(client.geometry()));
        assertEquals(7, calls.get());
    }

    @Test
    void stableSlotsAndReorderedSlotsReuseOnlyCurrentFrameNativeValues() {
        var calls = new AtomicInteger();
        var cache = new RenderProjectionCache<NativeValue>(box -> {
            calls.incrementAndGet();
            return new NativeValue(box);
        });
        var a = ZoneRenderGeometry.from(frame(WORLD, FIRST).overlay()).boxes().getFirst();
        var b = ZoneRenderGeometry.from(frame(WORLD, SECOND).overlay()).boxes().getFirst();
        var c = new ZoneRenderGeometry.Box(2, 3, 4, 5, 6, 7, 0xffffffff, 0x10ffffff, 4);
        var first = cache.prepare(new ZoneRenderGeometry(List.of(a, b, c)));
        assertEquals(3, calls.get());
        var next = cache.prepare(new ZoneRenderGeometry(List.of(a, c, b, a)));
        assertEquals(3, calls.get());
        assertSame(first.get(0), next.get(0));
        assertSame(first.get(2), next.get(1));
        assertSame(first.get(1), next.get(2));
        assertSame(first.get(0), next.get(3));
        var equalButNew = new ZoneRenderGeometry.Box(2, 3, 4, 5, 6, 7, 0xffffffff, 0x10ffffff, 4);
        var edited = cache.prepare(new ZoneRenderGeometry(List.of(a, equalButNew, b, a)));
        assertEquals(4, calls.get());
        assertSame(next.get(0), edited.get(0));
        assertNotSame(next.get(1), edited.get(1));
        assertEquals(next.get(1), edited.get(1));
        assertSame(next.get(2), edited.get(2));
        assertSame(next.get(3), edited.get(3));
        assertEquals(3, first.size());
        assertEquals(4, next.size());
        assertThrows(UnsupportedOperationException.class, () -> edited.set(0, first.get(1)));
    }

    @Test
    void emptyChannelReleasesNativeReferencesWithoutDisturbingIndependentLiveChannel() {
        var calls = new AtomicInteger();
        var overlay = new RenderProjectionCache<NativeValue>(box -> {
            calls.incrementAndGet();
            return new NativeValue(box);
        });
        var preview = new RenderProjectionCache<NativeValue>(box -> {
            calls.incrementAndGet();
            return new NativeValue(box);
        });
        var geometry = ZoneRenderGeometry.from(frame(WORLD, FIRST).overlay());
        var empty = new ZoneRenderGeometry(List.of());
        var first = overlay.prepare(geometry);
        var draft = preview.prepare(geometry);
        assertEquals(2, calls.get());
        assertTrue(!overlay.discardIfEmpty(geometry));
        assertTrue(!preview.discardIfEmpty(geometry));
        assertSame(first, overlay.prepare(geometry));
        assertSame(draft, preview.prepare(geometry));
        assertTrue(preview.discardIfEmpty(empty));
        assertTrue(preview.discardIfEmpty(empty));
        assertSame(first, overlay.prepare(geometry));
        assertNotSame(draft.getFirst(), preview.prepare(geometry).getFirst());
        assertEquals(3, calls.get());
        assertEquals(1, draft.size());
        assertTrue(overlay.discardIfEmpty(empty));
        assertNotSame(first.getFirst(), overlay.prepare(geometry).getFirst());
        assertEquals(4, calls.get());
    }

    @Test
    void invalidFactoryAndFailedProjectionNeverPublishPartialState() {
        assertThrows(NullPointerException.class, () -> new RenderProjectionCache<>(null));
        var original = ZoneRenderGeometry.from(frame(WORLD, FIRST).overlay());
        var changed = ZoneRenderGeometry.from(frame(WORLD, SECOND).overlay());
        var cache = new RenderProjectionCache<NativeValue>(box -> {
            if (box.strokeArgb() == changed.boxes().getFirst().strokeArgb()) {
                throw new IllegalStateException("fixture");
            }
            return new NativeValue(box);
        });
        var published = cache.prepare(original);
        assertThrows(NullPointerException.class, () -> cache.prepare(null));
        assertThrows(IllegalStateException.class, () -> cache.prepare(changed));
        assertSame(published, cache.prepare(original));
        assertThrows(NullPointerException.class, () -> new RenderProjectionCache<>(box -> null).prepare(original));
    }
}
