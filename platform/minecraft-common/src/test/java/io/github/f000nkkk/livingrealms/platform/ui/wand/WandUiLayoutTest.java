package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiGridLayout;
import io.github.f000nkkk.livingrealms.platform.ui.theme.RealmUiThemes;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiMetrics;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class WandUiLayoutTest {

    @Test
    void preservesSnapshotActionOrderAcrossViewportSizes() {
        var road = new NamespacedId("test", "road");
        var state = new WandUiState(new UUID(0, 1), new NamespacedId("test", "world"),
                RealmWandMode.CREATE, road, List.of(road), List.of(), none(), false, none(), none());
        var advanced = WandUiLayout.advanced(state, 120, 40, RealmUiThemes.DEFAULT.metrics());
        assertTrue(advanced.actions().isEmpty());
        assertTrue(state.coordinatesAvailable());
        var narrow = new WandUiLayout(state, 120, 40, RealmUiThemes.DEFAULT.metrics());
        var wide = new WandUiLayout(state, 240, 40, RealmUiThemes.DEFAULT.metrics());
        assertEquals(state.availableActions(), narrow.actions());
        assertEquals(List.of(new WandUiAction.Mode(RealmWandMode.VIEW),
                new WandUiAction.Mode(RealmWandMode.EDIT), WandUiAction.Simple.RESET_LAYERS), wide.actions());
        assertEquals(1, narrow.grid().columns());
        assertEquals(2, wide.grid().columns());
        assertEquals(28, narrow.grid().maxScroll());
        assertEquals(4, wide.grid().maxScroll());
        assertEquals(new UiGridLayout.Cell(0, 20, 118, 20), wide.grid().cell(2, 4));
        var compact = new WandUiLayout(state, 120, 40, new UiMetrics(36, 16, 2, 4, 1, 2));
        assertEquals(3, compact.grid().columns());
        assertEquals(16, compact.grid().contentHeight());
        assertEquals(wide.actions(), compact.actions());
        var input = wide.interaction();
        assertTrue(input.press(122, 1));
        assertEquals(some(wide.actions().get(1)), input.release(122, 1));
        assertEquals(none(), wide.interaction().release(122, 1));
        assertThrows(NullPointerException.class, () -> new WandUiLayout(state, 120, 40, null));
        assertThrows(UnsupportedOperationException.class, () -> wide.actions().clear());
        assertThrows(NullPointerException.class, () -> new WandUiLayout(null, 120, 40, RealmUiThemes.DEFAULT.metrics()));
        assertThrows(IllegalArgumentException.class, () -> new WandUiLayout(state, 0, 40, RealmUiThemes.DEFAULT.metrics()));
    }
}
