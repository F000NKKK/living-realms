package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import io.github.f000nkkk.livingrealms.platform.spatial.CornerOrder;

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

final class WandUiStateTest {

    private static final UUID TICKET = new UUID(0, 1);
    private static final UUID ZONE = new UUID(0, 2);
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId ROAD = new NamespacedId("test", "road");
    private static final NamespacedId HOUSE = new NamespacedId("test", "house");
    private static final NamespacedId INFRA = new NamespacedId("test", "infra");
    private static final NamespacedId FUNCTION = new NamespacedId("test", "function");
    private static final Cuboid BOUNDS = Cuboid.between(new BlockPoint(0, 0, 0), new BlockPoint(1, 2, 3));
    private static final Revision REVISION = new Revision(9);
    private static final WandUiState.Target TARGET = new WandUiState.Target(ZONE, ROAD, BOUNDS,
            REVISION, new Revision(7), new Revision(8));
    private static final List<NamespacedId> TYPES = List.of(ROAD, HOUSE);
    private static final List<WandUiState.Layer> LAYERS = List.of(
            new WandUiState.Layer(INFRA, true), new WandUiState.Layer(FUNCTION, false));

    private static WandUiState state(RealmWandMode mode, Option<Cuboid> selection, boolean complete,
            Option<WandUiState.Target> target, Option<WandUiState.Draft> draft) {
        return new WandUiState(TICKET, WORLD, mode, ROAD, TYPES, LAYERS, selection, complete, target, draft);
    }

    @Test
    void advancedActionsAndParameterizedCoordinatesAreIndependentOfHud() {
        var coords = new WandUiAction.Coordinates(BOUNDS.min(), BOUNDS.max());
        var create = state(RealmWandMode.CREATE, none(), false, none(), none());
        assertTrue(create.permits(coords));
        assertTrue(create.coordinatesAvailable());
        assertTrue(create.advancedActions().isEmpty());
        assertTrue(create.permits(new WandUiAction.Mode(RealmWandMode.VIEW)));
        assertFalse(create.permits(WandUiAction.Simple.CREATE));
        var view = state(RealmWandMode.VIEW, none(), false, some(TARGET), none());
        assertFalse(view.permits(coords));
        assertEquals(List.of(TARGET.action(WandUiAction.Operation.CAPTURE_SAMPLE),
                TARGET.action(WandUiAction.Operation.REQUEST_DELETE)), view.advancedActions());
        var edit = state(RealmWandMode.EDIT, none(), false, some(TARGET), none());
        assertFalse(edit.permits(coords));
        var draft = some(new WandUiState.Draft(HOUSE, BOUNDS));
        assertFalse(state(RealmWandMode.EDIT, none(), false, none(), draft).permits(coords));
        assertTrue(state(RealmWandMode.EDIT, none(), false, some(TARGET), draft).permits(coords));
        var confirm = new WandUiState(TICKET, WORLD, RealmWandMode.VIEW, ROAD, TYPES, LAYERS,
                none(), false, some(TARGET), none(), true);
        assertFalse(confirm.permits(coords));
        assertEquals(confirm.availableActions(), confirm.advancedActions());
        assertThrows(NullPointerException.class, () -> create.permits(null));
    }

    @Test
    void coordinatePrefillUsesActiveModeAndLogicalOrder() {
        var draftBounds = Cuboid.between(new BlockPoint(10, 20, 30), new BlockPoint(40, 50, 60));
        var draft = some(new WandUiState.Draft(HOUSE, draftBounds));
        for (var order : CornerOrder.values()) {
            var create = new WandUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD, TYPES, LAYERS,
                    some(BOUNDS), true, some(TARGET), draft, false, order);
            assertEquals(some(order.first(BOUNDS)), create.firstCoordinate());
            assertEquals(some(order.second(BOUNDS)), create.secondCoordinate());
            var edit = new WandUiState(TICKET, WORLD, RealmWandMode.EDIT, ROAD, TYPES, LAYERS,
                    some(BOUNDS), true, some(TARGET), draft, false, order);
            assertEquals(some(order.first(draftBounds)), edit.firstCoordinate());
            assertEquals(some(order.second(draftBounds)), edit.secondCoordinate());
        }
        var partial = state(RealmWandMode.CREATE, some(BOUNDS), false, some(TARGET), draft);
        assertEquals(some(BOUNDS.min()), partial.firstCoordinate());
        assertTrue(partial.secondCoordinate().isNone());
        for (var missing : List.of(
                state(RealmWandMode.CREATE, none(), false, none(), none()),
                state(RealmWandMode.VIEW, some(BOUNDS), true, some(TARGET), draft),
                state(RealmWandMode.EDIT, some(BOUNDS), true, none(), draft),
                state(RealmWandMode.EDIT, some(BOUNDS), true, some(TARGET), none()))) {
            assertTrue(missing.firstCoordinate().isNone());
            assertTrue(missing.secondCoordinate().isNone());
        }
        assertThrows(NullPointerException.class, () -> new WandUiState(TICKET, WORLD, RealmWandMode.CREATE,
                ROAD, TYPES, LAYERS, none(), false, none(), none(), false, null));
    }

    @Test
    void coordinateContextSurvivesTicketRenewalButNotSemanticChanges() {
        var draft = some(new WandUiState.Draft(HOUSE, BOUNDS));
        var target = some(TARGET);
        var original = state(RealmWandMode.EDIT, some(BOUNDS), true, target, draft);
        var renewed = new WandUiState(new UUID(0, 100), WORLD, RealmWandMode.EDIT, ROAD,
                List.of(ROAD, HOUSE, INFRA), List.of(new WandUiState.Layer(INFRA, false)),
                some(BOUNDS), true, target, draft);
        assertTrue(original.sameCoordinateContext(original));
        assertTrue(original.sameCoordinateContext(renewed));
        assertTrue(renewed.sameCoordinateContext(original));
        assertThrows(NullPointerException.class, () -> original.sameCoordinateContext(null));

        var changedTarget = some(new WandUiState.Target(ZONE, ROAD, BOUNDS, new Revision(10),
                TARGET.geometryRevision(), TARGET.contentRevision()));
        var otherBounds = Cuboid.between(new BlockPoint(1, 0, 0), new BlockPoint(3, 4, 5));
        for (var changed : List.of(
                new WandUiState(TICKET, new NamespacedId("test", "other"), RealmWandMode.EDIT,
                        ROAD, TYPES, LAYERS, some(BOUNDS), true, target, draft),
                new WandUiState(TICKET, WORLD, RealmWandMode.EDIT,
                        HOUSE, TYPES, LAYERS, some(BOUNDS), true, target, draft),
                state(RealmWandMode.CREATE, some(BOUNDS), true, target, draft),
                state(RealmWandMode.EDIT, some(BOUNDS), true, changedTarget, draft),
                state(RealmWandMode.EDIT, some(BOUNDS), true, target, some(new WandUiState.Draft(HOUSE, otherBounds))),
                state(RealmWandMode.EDIT, some(otherBounds), true, target, draft),
                state(RealmWandMode.EDIT, some(BOUNDS), false, target, draft),
                new WandUiState(TICKET, WORLD, RealmWandMode.EDIT, ROAD, TYPES, LAYERS,
                        some(BOUNDS), true, target, draft, false, CornerOrder.X),
                state(RealmWandMode.EDIT, some(BOUNDS), true, target, none()),
                state(RealmWandMode.VIEW, some(BOUNDS), true, target, none()))) {
            assertFalse(original.sameCoordinateContext(changed));
            assertFalse(changed.sameCoordinateContext(original));
        }
        var view = state(RealmWandMode.VIEW, none(), false, target, none());
        assertFalse(view.sameCoordinateContext(view));
        var create = state(RealmWandMode.CREATE, none(), false, none(), none());
        assertTrue(create.sameCoordinateContext(create));
    }

    @Test
    void creationShowsOnlyApplicableControls() {
        var empty = state(RealmWandMode.CREATE, none(), false, none(), none());
        assertEquals(List.of(new WandUiAction.Mode(RealmWandMode.VIEW),
                new WandUiAction.Mode(RealmWandMode.EDIT), new WandUiAction.Type(HOUSE, false),
                new WandUiAction.Layer(INFRA, false), new WandUiAction.Layer(FUNCTION, true),
                WandUiAction.Simple.RESET_LAYERS), empty.availableActions());
        var incomplete = state(RealmWandMode.CREATE, some(BOUNDS), false, none(), none());
        assertTrue(incomplete.availableActions().contains(WandUiAction.Simple.CLEAR_SELECTION));
        assertFalse(incomplete.availableActions().contains(WandUiAction.Simple.CREATE));
        var complete = state(RealmWandMode.CREATE, some(BOUNDS), true, none(), none());
        assertTrue(complete.availableActions().contains(WandUiAction.Simple.CREATE));
        assertTrue(complete.availableActions().contains(WandUiAction.Simple.CLEAR_SELECTION));
        assertThrows(UnsupportedOperationException.class, () -> complete.availableActions().clear());
    }

    @Test
    void targetAndDraftActionsCarryExactRevision() {
        var view = state(RealmWandMode.VIEW, none(), false, some(TARGET), none());
        assertTrue(view.availableActions().contains(TARGET.action(WandUiAction.Operation.INSPECT)));
        assertTrue(view.availableActions().contains(TARGET.action(WandUiAction.Operation.REFRESH)));
        assertTrue(view.availableActions().contains(TARGET.action(WandUiAction.Operation.CAPTURE_SAMPLE)));
        assertTrue(view.availableActions().contains(WandUiAction.Simple.CLEAR_TARGET));
        assertFalse(view.availableActions().contains(TARGET.action(WandUiAction.Operation.DELETE)));
        assertTrue(view.availableActions().contains(TARGET.action(WandUiAction.Operation.REQUEST_DELETE)));
        var viewWithDraft = state(RealmWandMode.VIEW, none(), false, some(TARGET),
                some(new WandUiState.Draft(HOUSE, BOUNDS)));
        assertFalse(viewWithDraft.availableActions().contains(TARGET.action(WandUiAction.Operation.REQUEST_DELETE)));
        assertFalse(viewWithDraft.availableActions().contains(TARGET.action(WandUiAction.Operation.CAPTURE_SAMPLE)));
        assertFalse(viewWithDraft.availableActions().contains(TARGET.action(WandUiAction.Operation.DELETE)));
        var edit = state(RealmWandMode.EDIT, none(), false, some(TARGET), none());
        assertTrue(edit.availableActions().contains(TARGET.action(WandUiAction.Operation.BEGIN_EDIT)));
        assertFalse(edit.availableActions().contains(TARGET.action(WandUiAction.Operation.CAPTURE_SAMPLE)));
        assertFalse(edit.availableActions().contains(TARGET.action(WandUiAction.Operation.CONFIRM_EDIT)));
        var draft = state(RealmWandMode.EDIT, none(), false, some(TARGET),
                some(new WandUiState.Draft(HOUSE, BOUNDS)));
        assertTrue(draft.availableActions().contains(new WandUiAction.Type(ROAD, true)));
        assertFalse(draft.availableActions().contains(new WandUiAction.Type(HOUSE, true)));
        assertTrue(draft.availableActions().contains(TARGET.action(WandUiAction.Operation.CONFIRM_EDIT)));
        assertTrue(draft.availableActions().contains(TARGET.action(WandUiAction.Operation.CANCEL_EDIT)));
        assertFalse(draft.availableActions().contains(TARGET.action(WandUiAction.Operation.BEGIN_EDIT)));
        for (var mode : List.of(RealmWandMode.VIEW, RealmWandMode.EDIT)) {
            var missing = state(mode, none(), false, none(), none());
            assertFalse(missing.availableActions().contains(WandUiAction.Simple.CLEAR_TARGET));
            assertTrue(missing.availableActions().stream().noneMatch(WandUiAction.Target.class::isInstance));
        }
        for (var snapshot : List.of(view, edit, draft)) {
            assertTrue(snapshot.availableActions().stream()
                    .allMatch(action -> WandUiActionPolicy.allows(snapshot.mode(), action)));
        }
    }

    @Test
    void projectsOnlyZonePropertiesAndFreezesCollections() {
        var zone = new SpatialZone(ZONE, new UUID(4, 5), new ZoneDefinition(WORLD, ROAD, BOUNDS),
                REVISION, new Revision(7), new Revision(8));
        assertEquals(TARGET, WandUiState.Target.from(zone));
        assertEquals(new WandUiAction.Target(WandUiAction.Operation.REFRESH, ZONE, REVISION),
                TARGET.action(WandUiAction.Operation.REFRESH));
        var types = new ArrayList<>(TYPES);
        var layers = new ArrayList<>(LAYERS);
        var snapshot = new WandUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD, types, layers,
                none(), false, none(), none());
        types.clear();
        layers.clear();
        assertEquals(TYPES, snapshot.types());
        assertEquals(LAYERS, snapshot.layers());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.types().clear());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.layers().clear());
    }

    @Test
    void confirmationRequiresAViewTargetWithoutDraft() {
        var confirmation = new WandUiState(TICKET, WORLD, RealmWandMode.VIEW, ROAD, TYPES, LAYERS,
                none(), false, some(TARGET), none(), true);
        assertTrue(confirmation.deleteConfirmation());
        assertFalse(state(RealmWandMode.VIEW, none(), false, some(TARGET), none()).deleteConfirmation());
        assertEquals(List.of(WandUiAction.Simple.OPEN, TARGET.action(WandUiAction.Operation.DELETE)),
                confirmation.availableActions());
        assertTrue(confirmation.availableActions().stream()
                .allMatch(action -> WandUiActionPolicy.allows(confirmation.mode(), action)));
        assertThrows(IllegalArgumentException.class, () -> new WandUiState(TICKET, WORLD,
                RealmWandMode.CREATE, ROAD, TYPES, LAYERS, none(), false, some(TARGET), none(), true));
        assertThrows(IllegalArgumentException.class, () -> new WandUiState(TICKET, WORLD,
                RealmWandMode.EDIT, ROAD, TYPES, LAYERS, none(), false, some(TARGET), none(), true));
        assertThrows(IllegalArgumentException.class, () -> new WandUiState(TICKET, WORLD,
                RealmWandMode.VIEW, ROAD, TYPES, LAYERS, none(), false, none(), none(), true));
        assertThrows(IllegalArgumentException.class, () -> new WandUiState(TICKET, WORLD,
                RealmWandMode.VIEW, ROAD, TYPES, LAYERS, none(), false, some(TARGET),
                some(new WandUiState.Draft(HOUSE, BOUNDS)), true));
    }

    @Test
    void rejectsNullFields() {
        assertThrows(NullPointerException.class, () -> new WandUiState.Layer(null, true));
        assertThrows(NullPointerException.class, () -> new WandUiState.Draft(null, BOUNDS));
        assertThrows(NullPointerException.class, () -> new WandUiState.Draft(ROAD, null));
        assertThrows(NullPointerException.class, () -> new WandUiState.Target(null, ROAD, BOUNDS, REVISION, REVISION, REVISION));
        assertThrows(NullPointerException.class, () -> new WandUiState.Target(ZONE, null, BOUNDS, REVISION, REVISION, REVISION));
        assertThrows(NullPointerException.class, () -> new WandUiState.Target(ZONE, ROAD, null, REVISION, REVISION, REVISION));
        assertThrows(NullPointerException.class, () -> new WandUiState.Target(ZONE, ROAD, BOUNDS, null, REVISION, REVISION));
        assertThrows(NullPointerException.class, () -> new WandUiState.Target(ZONE, ROAD, BOUNDS, REVISION, null, REVISION));
        assertThrows(NullPointerException.class, () -> new WandUiState.Target(ZONE, ROAD, BOUNDS, REVISION, REVISION, null));
        assertThrows(NullPointerException.class, () -> new WandUiState(null, WORLD, RealmWandMode.CREATE, ROAD, TYPES, LAYERS, none(), false, none(), none()));
        assertThrows(NullPointerException.class, () -> new WandUiState(TICKET, null, RealmWandMode.CREATE, ROAD, TYPES, LAYERS, none(), false, none(), none()));
        assertThrows(NullPointerException.class, () -> new WandUiState(TICKET, WORLD, null, ROAD, TYPES, LAYERS, none(), false, none(), none()));
        assertThrows(NullPointerException.class, () -> new WandUiState(TICKET, WORLD, RealmWandMode.CREATE, null, TYPES, LAYERS, none(), false, none(), none()));
        assertThrows(NullPointerException.class, () -> new WandUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD, null, LAYERS, none(), false, none(), none()));
        assertThrows(NullPointerException.class, () -> new WandUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD, TYPES, null, none(), false, none(), none()));
        assertThrows(NullPointerException.class, () -> new WandUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD, TYPES, LAYERS, null, false, none(), none()));
        assertThrows(NullPointerException.class, () -> new WandUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD, TYPES, LAYERS, none(), false, null, none()));
        assertThrows(NullPointerException.class, () -> new WandUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD, TYPES, LAYERS, none(), false, none(), null));
    }
}
