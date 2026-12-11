package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import io.github.f000nkkk.livingrealms.platform.spatial.CornerOrder;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;

import io.github.f000nkkk.livingrealms.platform.ui.UiState;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;

/** Private immutable server projection for a wand screen; never carries the owner's identity. */
public record WandUiState(UUID ticket, NamespacedId dimension, RealmWandMode mode,
        NamespacedId selectedType, List<NamespacedId> types, List<Layer> layers,
        Option<Cuboid> selectionPreview, boolean selectionComplete,
        Option<Target> target, Option<Draft> draft, boolean deleteConfirmation, CornerOrder coordinateOrder) implements UiState<WandUiAction, NamespacedId> {

    public record Layer(NamespacedId id, boolean visible) {
        public Layer {
            requireNonNull(id);
        }
    }

    public record Target(UUID id, NamespacedId type, Cuboid bounds, Revision revision,
            Revision geometryRevision, Revision contentRevision) {
        public Target {
            requireNonNull(id);
            requireNonNull(type);
            requireNonNull(bounds);
            requireNonNull(revision);
            requireNonNull(geometryRevision);
            requireNonNull(contentRevision);
        }

        public static Target from(SpatialZone zone) {
            return new Target(zone.id(), zone.definition().type(), zone.definition().bounds(),
                    zone.revision(), zone.geometryRevision(), zone.contentRevision());
        }

        public WandUiAction.Target action(WandUiAction.Operation operation) {
            return new WandUiAction.Target(operation, id, revision);
        }
    }

    public record Draft(NamespacedId type, Cuboid bounds) {
        public Draft {
            requireNonNull(type);
            requireNonNull(bounds);
        }
    }

    public WandUiState {
        requireNonNull(ticket);
        requireNonNull(dimension);
        requireNonNull(mode);
        requireNonNull(selectedType);
        types = List.copyOf(types);
        layers = List.copyOf(layers);
        requireNonNull(selectionPreview);
        requireNonNull(target);
        requireNonNull(draft);
        requireNonNull(coordinateOrder);
        if (deleteConfirmation && (mode != RealmWandMode.VIEW || target.isNone() || draft.isSome())) {
            throw new IllegalArgumentException("Delete confirmation requires a visible view target without draft");
        }
    }

    public WandUiState(UUID ticket, NamespacedId dimension, RealmWandMode mode,
            NamespacedId selectedType, List<NamespacedId> types, List<Layer> layers,
            Option<Cuboid> selectionPreview, boolean selectionComplete, Option<Target> target, Option<Draft> draft) {
        this(ticket, dimension, mode, selectedType, types, layers, selectionPreview, selectionComplete,
                target, draft, false);
    }

    public WandUiState(UUID ticket, NamespacedId dimension, RealmWandMode mode,
            NamespacedId selectedType, List<NamespacedId> types, List<Layer> layers,
            Option<Cuboid> selectionPreview, boolean selectionComplete, Option<Target> target, Option<Draft> draft,
            boolean deleteConfirmation) {
        this(ticket, dimension, mode, selectedType, types, layers, selectionPreview, selectionComplete,
                target, draft, deleteConfirmation, CornerOrder.NORMAL);
    }

    /** In CREATE, never prefill from an inactive draft retained from another mode. */
    private Option<Cuboid> coordinateBounds() {
        return switch (mode) {
            case CREATE -> selectionPreview;
            case VIEW -> none();
            case EDIT -> target.andThen(zone -> draft.map(Draft::bounds));
        };
    }

    public Option<BlockPoint> firstCoordinate() {
        return coordinateBounds().map(coordinateOrder::first);
    }

    public Option<BlockPoint> secondCoordinate() {
        return mode == RealmWandMode.CREATE && !selectionComplete
                ? none() : coordinateBounds().map(coordinateOrder::second);
    }

    @Override
    public NamespacedId context() {
        return dimension;
    }

    /** Presentation affordances only: the server revalidates every submitted action. */
    @Override
    public List<WandUiAction> availableActions() {
        if (deleteConfirmation) {
            var zone = target.toOptional().orElseThrow();
            return List.of(WandUiAction.Simple.OPEN, zone.action(WandUiAction.Operation.DELETE));
        }
        var actions = new ArrayList<WandUiAction>();
        for (var candidate : RealmWandMode.values()) {
            if (candidate != mode) {
                actions.add(new WandUiAction.Mode(candidate));
            }
        }
        actions.addAll(switch (mode) {
            case CREATE -> creationActions();
            case VIEW -> viewingActions();
            case EDIT -> editingActions();
        });
        for (var layer : layers) {
            actions.add(new WandUiAction.Layer(layer.id(), !layer.visible()));
        }
        actions.add(WandUiAction.Simple.RESET_LAYERS);
        return List.copyOf(actions);
    }

    public boolean coordinatesAvailable() {
        return !deleteConfirmation && (mode == RealmWandMode.CREATE
                || (mode == RealmWandMode.EDIT && target.isSome() && draft.isSome()));
    }

    /**
     * A renewed ticket or layer/catalog refresh may preserve the open coordinate form.
     * Changes to the actual editing context must invalidate its local draft.
     */
    public boolean sameCoordinateContext(WandUiState current) {
        requireNonNull(current);
        return coordinatesAvailable() && current.coordinatesAvailable()
                && dimension.equals(current.dimension)
                && mode == current.mode
                && selectedType.equals(current.selectedType)
                && target.equals(current.target)
                && draft.equals(current.draft)
                && selectionPreview.equals(current.selectionPreview)
                && selectionComplete == current.selectionComplete
                && coordinateOrder == current.coordinateOrder;
    }

    @Override
    public boolean permits(WandUiAction action) {
        requireNonNull(action);
        return action instanceof WandUiAction.Coordinates ? coordinatesAvailable()
                : UiState.super.permits(action);
    }

    /** M contains only actions not available through the HUD, apart from modal cancellation. */
    public List<WandUiAction> advancedActions() {
        if (deleteConfirmation) {
            return availableActions();
        }
        return availableActions().stream().filter(action -> !WandHudControls.allows(action)).toList();
    }

    private List<WandUiAction> creationActions() {
        var actions = new ArrayList<WandUiAction>();
        addTypes(actions, selectedType, false);
        if (selectionComplete) {
            actions.add(WandUiAction.Simple.CREATE);
        }
        if (selectionPreview.isSome()) {
            actions.add(WandUiAction.Simple.CLEAR_SELECTION);
        }
        return actions;
    }

    private List<WandUiAction> viewingActions() {
        return target.match(zone -> {
            var actions = new ArrayList<WandUiAction>();
            actions.add(zone.action(WandUiAction.Operation.INSPECT));
            actions.add(zone.action(WandUiAction.Operation.REFRESH));
            if (draft.isNone()) {
                actions.add(zone.action(WandUiAction.Operation.CAPTURE_SAMPLE));
                actions.add(zone.action(WandUiAction.Operation.REQUEST_DELETE));
            }
            actions.add(WandUiAction.Simple.CLEAR_TARGET);
            return List.copyOf(actions);
        }, List::of);
    }

    private List<WandUiAction> editingActions() {
        var actions = new ArrayList<WandUiAction>();
        target.inspect(zone -> {
            actions.add(zone.action(WandUiAction.Operation.INSPECT));
            draft.match(value -> {
                addTypes(actions, value.type(), true);
                actions.add(zone.action(WandUiAction.Operation.CONFIRM_EDIT));
                actions.add(zone.action(WandUiAction.Operation.CANCEL_EDIT));
                return true;
            }, () -> actions.add(zone.action(WandUiAction.Operation.BEGIN_EDIT)));
            actions.add(WandUiAction.Simple.CLEAR_TARGET);
        });
        return actions;
    }

    private void addTypes(List<WandUiAction> actions, NamespacedId current, boolean editing) {
        for (var type : types) {
            if (!type.equals(current)) {
                actions.add(new WandUiAction.Type(type, editing));
            }
        }
    }
}
