package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneDefinition;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RealmUiStateTest {

    private static final UUID TICKET = new UUID(0, 1);
    private static final UUID ZONE = new UUID(0, 2);
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId ROAD = new NamespacedId("test", "road");
    private static final NamespacedId HOUSE = new NamespacedId("test", "house");
    private static final NamespacedId INFRA = new NamespacedId("test", "infra");
    private static final NamespacedId FUNCTION = new NamespacedId("test", "function");
    private static final Cuboid BOUNDS = Cuboid.between(new BlockPoint(0, 0, 0), new BlockPoint(1, 2, 3));
    private static final Revision REVISION = new Revision(9);
    private static final RealmUiState.Target TARGET = new RealmUiState.Target(ZONE, ROAD, BOUNDS,
            REVISION, new Revision(7), new Revision(8));
    private static final List<NamespacedId> TYPES = List.of(ROAD, HOUSE);
    private static final List<RealmUiState.Layer> LAYERS = List.of(
            new RealmUiState.Layer(INFRA, true), new RealmUiState.Layer(FUNCTION, false));

    private static RealmUiState state(RealmWandMode mode, Option<Cuboid> selection, boolean complete,
            Option<RealmUiState.Target> target, Option<RealmUiState.Draft> draft) {
        return new RealmUiState(TICKET, WORLD, mode, ROAD, TYPES, LAYERS, selection, complete, target, draft);
    }

    @Test
    void creationShowsOnlyApplicableControls() {
        var empty = state(RealmWandMode.CREATE, none(), false, none(), none());
        assertEquals(List.of(new RealmUiAction.Mode(RealmWandMode.VIEW),
                new RealmUiAction.Mode(RealmWandMode.EDIT), new RealmUiAction.Type(HOUSE, false),
                new RealmUiAction.Layer(INFRA, false), new RealmUiAction.Layer(FUNCTION, true),
                RealmUiAction.Simple.RESET_LAYERS), empty.availableActions());
        var incomplete = state(RealmWandMode.CREATE, some(BOUNDS), false, none(), none());
        assertTrue(incomplete.availableActions().contains(RealmUiAction.Simple.CLEAR_SELECTION));
        assertFalse(incomplete.availableActions().contains(RealmUiAction.Simple.CREATE));
        var complete = state(RealmWandMode.CREATE, some(BOUNDS), true, none(), none());
        assertTrue(complete.availableActions().contains(RealmUiAction.Simple.CREATE));
        assertTrue(complete.availableActions().contains(RealmUiAction.Simple.CLEAR_SELECTION));
        assertThrows(UnsupportedOperationException.class, () -> complete.availableActions().clear());
    }

    @Test
    void targetAndDraftActionsCarryExactRevision() {
        var view = state(RealmWandMode.VIEW, none(), false, some(TARGET), none());
        assertTrue(view.availableActions().contains(TARGET.action(RealmUiAction.Operation.INSPECT)));
        assertTrue(view.availableActions().contains(TARGET.action(RealmUiAction.Operation.REFRESH)));
        assertTrue(view.availableActions().contains(RealmUiAction.Simple.CLEAR_TARGET));
        assertFalse(view.availableActions().contains(TARGET.action(RealmUiAction.Operation.DELETE)));
        var edit = state(RealmWandMode.EDIT, none(), false, some(TARGET), none());
        assertTrue(edit.availableActions().contains(TARGET.action(RealmUiAction.Operation.BEGIN_EDIT)));
        assertFalse(edit.availableActions().contains(TARGET.action(RealmUiAction.Operation.CONFIRM_EDIT)));
        var draft = state(RealmWandMode.EDIT, none(), false, some(TARGET),
                some(new RealmUiState.Draft(HOUSE, BOUNDS)));
        assertTrue(draft.availableActions().contains(new RealmUiAction.Type(ROAD, true)));
        assertFalse(draft.availableActions().contains(new RealmUiAction.Type(HOUSE, true)));
        assertTrue(draft.availableActions().contains(TARGET.action(RealmUiAction.Operation.CONFIRM_EDIT)));
        assertTrue(draft.availableActions().contains(TARGET.action(RealmUiAction.Operation.CANCEL_EDIT)));
        assertFalse(draft.availableActions().contains(TARGET.action(RealmUiAction.Operation.BEGIN_EDIT)));
        for (var mode : List.of(RealmWandMode.VIEW, RealmWandMode.EDIT)) {
            var missing = state(mode, none(), false, none(), none());
            assertFalse(missing.availableActions().contains(RealmUiAction.Simple.CLEAR_TARGET));
            assertTrue(missing.availableActions().stream().noneMatch(RealmUiAction.Target.class::isInstance));
        }
        for (var snapshot : List.of(view, edit, draft)) {
            assertTrue(snapshot.availableActions().stream()
                    .allMatch(action -> RealmUiActionPolicy.allows(snapshot.mode(), action)));
        }
    }

    @Test
    void projectsOnlyZonePropertiesAndFreezesCollections() {
        var zone = new SpatialZone(ZONE, new UUID(4, 5), new ZoneDefinition(WORLD, ROAD, BOUNDS),
                REVISION, new Revision(7), new Revision(8));
        assertEquals(TARGET, RealmUiState.Target.from(zone));
        assertEquals(new RealmUiAction.Target(RealmUiAction.Operation.REFRESH, ZONE, REVISION),
                TARGET.action(RealmUiAction.Operation.REFRESH));
        var types = new ArrayList<>(TYPES);
        var layers = new ArrayList<>(LAYERS);
        var snapshot = new RealmUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD, types, layers,
                none(), false, none(), none());
        types.clear();
        layers.clear();
        assertEquals(TYPES, snapshot.types());
        assertEquals(LAYERS, snapshot.layers());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.types().clear());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.layers().clear());
    }

    @Test
    void rejectsNullFields() {
        assertThrows(NullPointerException.class, () -> new RealmUiState.Layer(null, true));
        assertThrows(NullPointerException.class, () -> new RealmUiState.Draft(null, BOUNDS));
        assertThrows(NullPointerException.class, () -> new RealmUiState.Draft(ROAD, null));
        assertThrows(NullPointerException.class, () -> new RealmUiState.Target(null, ROAD, BOUNDS, REVISION, REVISION, REVISION));
        assertThrows(NullPointerException.class, () -> new RealmUiState.Target(ZONE, null, BOUNDS, REVISION, REVISION, REVISION));
        assertThrows(NullPointerException.class, () -> new RealmUiState.Target(ZONE, ROAD, null, REVISION, REVISION, REVISION));
        assertThrows(NullPointerException.class, () -> new RealmUiState.Target(ZONE, ROAD, BOUNDS, null, REVISION, REVISION));
        assertThrows(NullPointerException.class, () -> new RealmUiState.Target(ZONE, ROAD, BOUNDS, REVISION, null, REVISION));
        assertThrows(NullPointerException.class, () -> new RealmUiState.Target(ZONE, ROAD, BOUNDS, REVISION, REVISION, null));
        assertThrows(NullPointerException.class, () -> new RealmUiState(null, WORLD, RealmWandMode.CREATE, ROAD, TYPES, LAYERS, none(), false, none(), none()));
        assertThrows(NullPointerException.class, () -> new RealmUiState(TICKET, null, RealmWandMode.CREATE, ROAD, TYPES, LAYERS, none(), false, none(), none()));
        assertThrows(NullPointerException.class, () -> new RealmUiState(TICKET, WORLD, null, ROAD, TYPES, LAYERS, none(), false, none(), none()));
        assertThrows(NullPointerException.class, () -> new RealmUiState(TICKET, WORLD, RealmWandMode.CREATE, null, TYPES, LAYERS, none(), false, none(), none()));
        assertThrows(NullPointerException.class, () -> new RealmUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD, null, LAYERS, none(), false, none(), none()));
        assertThrows(NullPointerException.class, () -> new RealmUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD, TYPES, null, none(), false, none(), none()));
        assertThrows(NullPointerException.class, () -> new RealmUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD, TYPES, LAYERS, null, false, none(), none()));
        assertThrows(NullPointerException.class, () -> new RealmUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD, TYPES, LAYERS, none(), false, null, none()));
        assertThrows(NullPointerException.class, () -> new RealmUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD, TYPES, LAYERS, none(), false, none(), null));
    }
}
