package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiGridLayout;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class WandUiLayoutTest {

    @Test
    void preservesSnapshotActionOrderAcrossViewportSizes() {
        var road = new NamespacedId("test", "road");
        var state = new WandUiState(new UUID(0, 1), new NamespacedId("test", "world"),
                RealmWandMode.CREATE, road, List.of(road), List.of(), none(), false, none(), none());
        var narrow = new WandUiLayout(state, 120, 40);
        var wide = new WandUiLayout(state, 240, 40);
        assertEquals(state.availableActions(), narrow.actions());
        assertEquals(List.of(new WandUiAction.Mode(RealmWandMode.VIEW),
                new WandUiAction.Mode(RealmWandMode.EDIT), WandUiAction.Simple.RESET_LAYERS), wide.actions());
        assertEquals(1, narrow.grid().columns());
        assertEquals(2, wide.grid().columns());
        assertEquals(28, narrow.grid().maxScroll());
        assertEquals(4, wide.grid().maxScroll());
        assertEquals(new UiGridLayout.Cell(0, 20, 118, 20), wide.grid().cell(2, 4));
        assertThrows(UnsupportedOperationException.class, () -> wide.actions().clear());
        assertThrows(NullPointerException.class, () -> new WandUiLayout(null, 120, 40));
        assertThrows(IllegalArgumentException.class, () -> new WandUiLayout(state, 0, 40));
    }
}
