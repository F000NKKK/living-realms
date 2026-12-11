package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.List;
import java.util.UUID;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class WandHudControlsTest {
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId ROAD = new NamespacedId("test", "road");
    private static final NamespacedId HOUSE = new NamespacedId("test", "house");
    private static final NamespacedId CURB = new NamespacedId("test", "curb");
    private static final List<NamespacedId> TYPES = List.of(ROAD, HOUSE, CURB);
    private static final Cuboid BOUNDS = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(1, 1, 1));
    private static final WandUiState.Target TARGET = new WandUiState.Target(new UUID(0, 2), ROAD, BOUNDS,
            Revision.INITIAL, Revision.INITIAL, Revision.INITIAL);

    private static WandUiState state(RealmWandMode mode, Option<WandUiState.Draft> draft, boolean confirmation) {
        return new WandUiState(new UUID(0, 1), WORLD, mode, ROAD, TYPES, List.of(),
                none(), false, some(TARGET), draft, confirmation);
    }

    @Test
    void contextGesturesRequireTheSnapshotAffordance() {
        var primary = WandHudControls.Gesture.PRIMARY;
        var cancel = WandHudControls.Gesture.CANCEL;
        var refresh = WandHudControls.Gesture.REFRESH_TARGET;
        var reset = WandHudControls.Gesture.RESET_LAYERS;
        var empty = new WandUiState(new UUID(0, 1), WORLD, RealmWandMode.CREATE, ROAD, TYPES,
                List.of(), none(), false, none(), none());
        assertEquals(none(), WandHudControls.resolve(empty, primary));
        assertEquals(none(), WandHudControls.resolve(empty, cancel));
        assertEquals(none(), WandHudControls.resolve(empty, refresh));
        assertEquals(some(WandUiAction.Simple.RESET_LAYERS), WandHudControls.resolve(empty, reset));
        var partial = new WandUiState(empty.ticket(), WORLD, RealmWandMode.CREATE, ROAD, TYPES,
                List.of(), some(BOUNDS), false, none(), none());
        assertEquals(none(), WandHudControls.resolve(partial, primary));
        assertEquals(some(WandUiAction.Simple.CLEAR_SELECTION), WandHudControls.resolve(partial, cancel));
        var complete = new WandUiState(empty.ticket(), WORLD, RealmWandMode.CREATE, ROAD, TYPES,
                List.of(), some(BOUNDS), true, none(), none());
        assertEquals(some(WandUiAction.Simple.CREATE), WandHudControls.resolve(complete, primary));
        var view = state(RealmWandMode.VIEW, none(), false);
        assertEquals(some(TARGET.action(WandUiAction.Operation.INSPECT)), WandHudControls.resolve(view, primary));
        assertEquals(some(TARGET.action(WandUiAction.Operation.REFRESH)), WandHudControls.resolve(view, refresh));
        assertEquals(some(WandUiAction.Simple.CLEAR_TARGET), WandHudControls.resolve(view, cancel));
        var edit = state(RealmWandMode.EDIT, none(), false);
        assertEquals(some(TARGET.action(WandUiAction.Operation.BEGIN_EDIT)), WandHudControls.resolve(edit, primary));
        assertEquals(some(WandUiAction.Simple.CLEAR_TARGET), WandHudControls.resolve(edit, cancel));
        assertEquals(none(), WandHudControls.resolve(edit, refresh));
        var draft = state(RealmWandMode.EDIT, some(new WandUiState.Draft(HOUSE, BOUNDS)), false);
        assertEquals(some(TARGET.action(WandUiAction.Operation.CONFIRM_EDIT)), WandHudControls.resolve(draft, primary));
        assertEquals(some(TARGET.action(WandUiAction.Operation.CANCEL_EDIT)), WandHudControls.resolve(draft, cancel));
        for (var gesture : WandHudControls.Gesture.values()) {
            assertEquals(none(), WandHudControls.resolve(state(RealmWandMode.VIEW, none(), true), gesture));
        }
        assertThrows(NullPointerException.class, () -> WandHudControls.resolve(null, primary));
        assertThrows(NullPointerException.class, () -> WandHudControls.resolve(empty, null));
    }

    @Test
    void hudPolicyExplicitlyExcludesDeletionAndLifecycle() {
        assertTrue(WandHudControls.allows(new WandUiAction.Mode(RealmWandMode.VIEW)));
        assertTrue(WandHudControls.allows(new WandUiAction.Type(ROAD, false)));
        assertTrue(WandHudControls.allows(new WandUiAction.Layer(ROAD, true)));
        assertTrue(WandHudControls.allows(new WandUiAction.Layer(ROAD, false)));
        assertEquals(false, WandHudControls.allows(new WandUiAction.Coordinates(BOUNDS.min(), BOUNDS.max())));
        for (var action : WandUiAction.Simple.values()) {
            boolean expected = List.of(WandUiAction.Simple.CREATE, WandUiAction.Simple.CLEAR_SELECTION,
                    WandUiAction.Simple.CLEAR_TARGET, WandUiAction.Simple.RESET_LAYERS).contains(action);
            assertEquals(expected, WandHudControls.allows(action));
        }
        for (var operation : WandUiAction.Operation.values()) {
            assertEquals(operation != WandUiAction.Operation.DELETE && operation != WandUiAction.Operation.REQUEST_DELETE
                    && operation != WandUiAction.Operation.CAPTURE_SAMPLE,
                    WandHudControls.allows(TARGET.action(operation)));
        }
        assertThrows(NullPointerException.class, () -> WandHudControls.allows(null));
    }

    @Test
    void selectsLayersByIdentityAndTogglesAuthoritativeVisibility() {
        var road = new WandUiState.Layer(ROAD, true);
        var house = new WandUiState.Layer(HOUSE, false);
        var view = new WandUiState(new UUID(0, 1), WORLD, RealmWandMode.VIEW, ROAD, TYPES,
                List.of(road, house), none(), false, some(TARGET), none());
        assertEquals(some(road), WandHudControls.currentLayer(view, none()));
        assertEquals(some(road), WandHudControls.currentLayer(view, some(CURB)));
        assertEquals(some(house), WandHudControls.currentLayer(view, some(HOUSE)));
        assertEquals(some(HOUSE), WandHudControls.cycleLayer(view, some(ROAD), true));
        assertEquals(some(ROAD), WandHudControls.cycleLayer(view, some(HOUSE), true));
        assertEquals(some(HOUSE), WandHudControls.cycleLayer(view, some(ROAD), false));
        assertEquals(some(ROAD), WandHudControls.cycleLayer(view, some(HOUSE), false));
        var hide = new WandUiAction.Layer(ROAD, false);
        var show = new WandUiAction.Layer(HOUSE, true);
        assertEquals(some(hide), WandHudControls.toggleLayer(view, none()));
        assertEquals(some(show), WandHudControls.toggleLayer(view, some(HOUSE)));
        assertTrue(view.availableActions().contains(hide));
        assertTrue(view.availableActions().contains(show));
        var reordered = new WandUiState(view.ticket(), WORLD, view.mode(), ROAD, TYPES,
                List.of(house, road), none(), false, some(TARGET), none());
        assertEquals(some(road), WandHudControls.currentLayer(reordered, some(ROAD)));
        var single = new WandUiState(view.ticket(), WORLD, view.mode(), ROAD, TYPES,
                List.of(house), none(), false, some(TARGET), none());
        assertEquals(some(house), WandHudControls.currentLayer(single, some(ROAD)));
        assertEquals(none(), WandHudControls.cycleLayer(single, none(), true));
        var empty = state(RealmWandMode.VIEW, none(), false);
        assertEquals(none(), WandHudControls.currentLayer(empty, none()));
        assertEquals(none(), WandHudControls.cycleLayer(empty, none(), true));
        assertEquals(none(), WandHudControls.toggleLayer(empty, none()));
        var confirmation = new WandUiState(view.ticket(), WORLD, view.mode(), ROAD, TYPES,
                List.of(road, house), none(), false, some(TARGET), none(), true);
        assertEquals(none(), WandHudControls.currentLayer(confirmation, some(ROAD)));
        assertEquals(none(), WandHudControls.cycleLayer(confirmation, some(ROAD), true));
        assertEquals(none(), WandHudControls.toggleLayer(confirmation, some(ROAD)));
        assertThrows(NullPointerException.class, () -> WandHudControls.currentLayer(null, none()));
        assertThrows(NullPointerException.class, () -> WandHudControls.currentLayer(view, null));
    }

    @Test
    void cyclesModesAndRespectsConfirmation() {
        var modes = List.of(RealmWandMode.CREATE, RealmWandMode.VIEW, RealmWandMode.EDIT);
        for (int i = 0; i < modes.size(); i++) {
            var state = state(modes.get(i), none(), false);
            var next = new WandUiAction.Mode(modes.get((i + 1) % modes.size()));
            var previous = new WandUiAction.Mode(modes.get(Math.floorMod(i - 1, modes.size())));
            assertEquals(some(next), WandHudControls.cycleMode(state, true));
            assertEquals(some(previous), WandHudControls.cycleMode(state, false));
            assertTrue(state.availableActions().contains(next));
            assertTrue(state.availableActions().contains(previous));
        }
        var confirmation = state(RealmWandMode.VIEW, none(), true);
        assertEquals(none(), WandHudControls.cycleMode(confirmation, true));
        assertEquals(none(), WandHudControls.cycleType(confirmation, true));
    }

    @Test
    void cyclesCreationAndDraftTypesOnly() {
        var create = state(RealmWandMode.CREATE, none(), false);
        assertEquals(some(ROAD), WandHudControls.currentType(create));
        assertEquals(some(new WandUiAction.Type(HOUSE, false)), WandHudControls.cycleType(create, true));
        assertEquals(some(new WandUiAction.Type(CURB, false)), WandHudControls.cycleType(create, false));
        var edit = state(RealmWandMode.EDIT, some(new WandUiState.Draft(HOUSE, BOUNDS)), false);
        assertEquals(some(HOUSE), WandHudControls.currentType(edit));
        assertEquals(some(new WandUiAction.Type(CURB, true)), WandHudControls.cycleType(edit, true));
        assertEquals(some(new WandUiAction.Type(ROAD, true)), WandHudControls.cycleType(edit, false));
        assertTrue(edit.availableActions().contains(new WandUiAction.Type(CURB, true)));
        var emptyEdit = state(RealmWandMode.EDIT, none(), false);
        assertEquals(none(), WandHudControls.currentType(emptyEdit));
        assertEquals(none(), WandHudControls.cycleType(emptyEdit, true));
        var view = state(RealmWandMode.VIEW, none(), false);
        assertEquals(none(), WandHudControls.currentType(view));
        assertEquals(none(), WandHudControls.cycleType(view, false));
        var single = new WandUiState(new UUID(0, 1), WORLD, RealmWandMode.CREATE, ROAD,
                List.of(ROAD), List.of(), none(), false, none(), none());
        assertEquals(none(), WandHudControls.cycleType(single, true));
        assertThrows(NullPointerException.class, () -> WandHudControls.currentType(null));
        assertThrows(NullPointerException.class, () -> WandHudControls.cycleMode(null, true));
        assertThrows(NullPointerException.class, () -> WandHudControls.cycleType(null, true));
    }
}
