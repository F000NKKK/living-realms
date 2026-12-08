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
