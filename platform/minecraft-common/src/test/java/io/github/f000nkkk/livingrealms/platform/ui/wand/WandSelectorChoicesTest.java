package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandSelectorChoices.Kind;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class WandSelectorChoicesTest {
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId ROAD = new NamespacedId("test", "road");
    private static final NamespacedId HOUSE = new NamespacedId("test", "house");
    private static final Cuboid BOUNDS = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(1, 1, 1));
    private static final WandUiState.Target TARGET = new WandUiState.Target(new UUID(0, 2), ROAD, BOUNDS,
            Revision.INITIAL, Revision.INITIAL, Revision.INITIAL);

    @Test
    void choicesAreAuthoritativeAlternativesAndConfirmationHasNone() {
        for (var mode : RealmWandMode.values()) {
            var draft = mode == RealmWandMode.EDIT ? some(new WandUiState.Draft(HOUSE, BOUNDS))
                    : io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.<WandUiState.Draft>none();
            var state = new WandUiState(new UUID(0, 1), WORLD, mode, ROAD, List.of(ROAD, HOUSE),
                    List.of(), none(), false, some(TARGET), draft);
            var choices = WandSelectorChoices.from(state);
            assertEquals(2, choices.options(Kind.MODE).size());
            assertEquals(some(Kind.MODE), choices.atRow(0));
            assertEquals(0, choices.row(Kind.MODE));
            for (var action : choices.options(Kind.MODE)) {
                assertTrue(state.permits(action));
            }
            switch (mode) {
                case CREATE -> {
                    assertEquals(List.of(new WandUiAction.Type(HOUSE, false)), choices.options(Kind.TYPE));
                    assertEquals(1, choices.row(Kind.TYPE));
                    assertEquals(some(Kind.TYPE), choices.atRow(1));
                    assertEquals(none(), choices.atRow(2));
                }
                case EDIT -> {
                    assertEquals(List.of(new WandUiAction.Type(ROAD, true)), choices.options(Kind.TYPE));
                    assertEquals(2, choices.row(Kind.TYPE));
                    assertEquals(some(Kind.TYPE), choices.atRow(2));
                    assertEquals(none(), choices.atRow(1));
                }
                case VIEW -> {
                    assertEquals(List.of(), choices.options(Kind.TYPE));
                    assertEquals(-1, choices.row(Kind.TYPE));
                    assertEquals(none(), choices.atRow(-1));
                    assertEquals(none(), choices.atRow(1));
                }
            }
            assertThrows(UnsupportedOperationException.class, () -> choices.options(Kind.MODE).clear());
        }
        var confirmation = WandSelectorChoices.from(new WandUiState(new UUID(0, 1), WORLD,
                RealmWandMode.VIEW, ROAD, List.of(ROAD, HOUSE), List.of(), none(), false, some(TARGET), none(), true));
        assertTrue(confirmation.options(Kind.MODE).isEmpty());
        assertEquals(none(), confirmation.atRow(0));
        var only = WandSelectorChoices.from(new WandUiState(new UUID(0, 1), WORLD,
                RealmWandMode.CREATE, ROAD, List.of(ROAD), List.of(), none(), false, none(), none()));
        assertEquals(none(), only.atRow(1));
        assertThrows(NullPointerException.class, () -> WandSelectorChoices.from(null));
    }
}
