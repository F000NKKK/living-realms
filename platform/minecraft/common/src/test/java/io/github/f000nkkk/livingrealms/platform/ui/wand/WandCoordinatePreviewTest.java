package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneRenderGeometry;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class WandCoordinatePreviewTest {
    @Test
    void inclusiveDimensionsAndVolumeFollowOnlyAdmittedCachedGeometry() {
        var preview = new WandCoordinatePreview();
        assertTrue(preview.dimensions().isNone());
        var bounds = Cuboid.between(new BlockPoint(3, 10, -5), new BlockPoint(-7, 4, -2));
        preview.update(some(bounds), -64, 319);
        assertEquals(some(new WandCoordinatePreview.Dimensions(11, 7, 4, 308)), preview.dimensions());
        var cached = preview.dimensions();
        preview.update(some(bounds), -64, 319);
        assertSame(cached, preview.dimensions());
        preview.update(some(bounds), 5, 319);
        assertTrue(preview.dimensions().isNone());
        var point = new BlockPoint(-1, 0, 7);
        preview.update(some(Cuboid.between(point, point)), -64, 319);
        assertEquals(some(new WandCoordinatePreview.Dimensions(1, 1, 1, 1)), preview.dimensions());
        preview.update(some(Cuboid.between(new BlockPoint(0, 0, 0), new BlockPoint(255, 255, 255))), -64, 319);
        assertEquals(some(new WandCoordinatePreview.Dimensions(256, 256, 256, 16_777_216)), preview.dimensions());
        preview.update(some(Cuboid.between(new BlockPoint(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE),
                new BlockPoint(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE))), -64, 319);
        assertTrue(preview.dimensions().isNone());
        preview.update(none(), -64, 319);
        assertTrue(preview.dimensions().isNone());
    }

    @Test
    void cachesDiagnosticAlongsideGeometryAndClearsItOnIncompleteInput() {
        var preview = new WandCoordinatePreview();
        assertTrue(preview.admission().isNone());
        var bounds = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(256, 255, 255));
        assertSame(WandCoordinatePreview.EMPTY, preview.update(some(bounds), -64, 319));
        assertEquals(some(WandCoordinateLimits.Admission.VOLUME), preview.admission());
        var cached = preview.admission();
        assertSame(WandCoordinatePreview.EMPTY, preview.update(some(bounds), -64, 319));
        assertSame(cached, preview.admission());
        assertSame(WandCoordinatePreview.EMPTY, preview.update(some(bounds), 1, 319));
        assertEquals(some(WandCoordinateLimits.Admission.HEIGHT), preview.admission());
        int limit = WandCoordinateLimits.WORLD_LIMIT;
        var outside = new Cuboid(new BlockPoint(limit+1, 0, 0), new BlockPoint(limit+1, 0, 0));
        assertSame(WandCoordinatePreview.EMPTY, preview.update(some(outside), -64, 319));
        assertEquals(some(WandCoordinateLimits.Admission.HORIZONTAL), preview.admission());
        var valid = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(1, 1, 1));
        assertEquals(1, preview.update(some(valid), -64, 319).boxes().size());
        assertEquals(some(WandCoordinateLimits.Admission.VALID), preview.admission());
        assertSame(WandCoordinatePreview.EMPTY, preview.update(none(), -64, 319));
        assertTrue(preview.admission().isNone());
    }

    @Test
    void reusesOnlyCurrentValidGeometryAndDiscardsInvalidOrIncompleteDrafts() {
        var preview = new WandCoordinatePreview();
        var bounds = new Cuboid(new BlockPoint(-5, -64, 7), new BlockPoint(10, 0, 12));
        assertSame(WandCoordinatePreview.EMPTY, preview.update(none(), 0, 0));
        assertSame(WandCoordinatePreview.EMPTY, preview.update(none(), -64, 319));
        var geometry = preview.update(some(bounds), -64, 319);
        assertEquals(1, geometry.boxes().size());
        assertEquals(new ZoneRenderGeometry.Box(-5, -64, 7, 11, 1, 13,
                0xff93c5fd, 0x2493c5fd, 2), geometry.boxes().getFirst());
        for (int i = 0; i < 100; i++) {
            assertSame(geometry, preview.update(some(bounds), -64, 319));
        }
        assertSame(WandCoordinatePreview.EMPTY, preview.update(some(bounds), 0, 319));
        assertSame(WandCoordinatePreview.EMPTY, preview.update(some(bounds), 0, 255));
        assertSame(WandCoordinatePreview.EMPTY, preview.update(none(), 0, 255));
        var restored = preview.update(some(bounds), -64, 319);
        assertEquals(geometry, restored);
        assertNotSame(geometry, restored);
        assertSame(WandCoordinatePreview.EMPTY, preview.update(none(), -64, 319));
        assertThrows(NullPointerException.class, () -> preview.update(null, 0, 0));
    }
}
