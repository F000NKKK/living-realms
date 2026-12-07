package io.github.f000nkkk.livingrealms.platform.spatial;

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

/** Private immutable server projection for a wand screen; never carries the owner's identity. */
public record RealmUiState(UUID ticket, NamespacedId dimension, RealmWandMode mode,
        NamespacedId selectedType, List<NamespacedId> types, List<Layer> layers,
        Option<Cuboid> selectionPreview, boolean selectionComplete,
        Option<Target> target, Option<Draft> draft) implements UiState<RealmUiAction, NamespacedId> {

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

        public RealmUiAction.Target action(RealmUiAction.Operation operation) {
            return new RealmUiAction.Target(operation, id, revision);
        }
    }

    public record Draft(NamespacedId type, Cuboid bounds) {
        public Draft {
            requireNonNull(type);
            requireNonNull(bounds);
        }
    }

    public RealmUiState {
        requireNonNull(ticket);
        requireNonNull(dimension);
        requireNonNull(mode);
        requireNonNull(selectedType);
        types = List.copyOf(types);
        layers = List.copyOf(layers);
        requireNonNull(selectionPreview);
        requireNonNull(target);
        requireNonNull(draft);
    }

    @Override
    public NamespacedId context() {
        return dimension;
    }

    /** Presentation affordances only: the server revalidates every submitted action. */
    @Override
    public List<RealmUiAction> availableActions() {
        var actions = new ArrayList<RealmUiAction>();
        for (var candidate : RealmWandMode.values()) {
            if (candidate != mode) {
                actions.add(new RealmUiAction.Mode(candidate));
            }
        }
        actions.addAll(switch (mode) {
            case CREATE -> creationActions();
            case VIEW -> target.match(zone -> List.of(zone.action(RealmUiAction.Operation.INSPECT),
                    zone.action(RealmUiAction.Operation.REFRESH), RealmUiAction.Simple.CLEAR_TARGET), List::of);
            case EDIT -> editingActions();
        });
        for (var layer : layers) {
            actions.add(new RealmUiAction.Layer(layer.id(), !layer.visible()));
        }
        actions.add(RealmUiAction.Simple.RESET_LAYERS);
        return List.copyOf(actions);
    }

    private List<RealmUiAction> creationActions() {
        var actions = new ArrayList<RealmUiAction>();
        addTypes(actions, selectedType, false);
        if (selectionComplete) {
            actions.add(RealmUiAction.Simple.CREATE);
        }
        if (selectionPreview.isSome()) {
            actions.add(RealmUiAction.Simple.CLEAR_SELECTION);
        }
        return actions;
    }

    private List<RealmUiAction> editingActions() {
        var actions = new ArrayList<RealmUiAction>();
        target.inspect(zone -> {
            actions.add(zone.action(RealmUiAction.Operation.INSPECT));
            draft.match(value -> {
                addTypes(actions, value.type(), true);
                actions.add(zone.action(RealmUiAction.Operation.CONFIRM_EDIT));
                actions.add(zone.action(RealmUiAction.Operation.CANCEL_EDIT));
                return true;
            }, () -> actions.add(zone.action(RealmUiAction.Operation.BEGIN_EDIT)));
            actions.add(RealmUiAction.Simple.CLEAR_TARGET);
        });
        return actions;
    }

    private void addTypes(List<RealmUiAction> actions, NamespacedId current, boolean editing) {
        for (var type : types) {
            if (!type.equals(current)) {
                actions.add(new RealmUiAction.Type(type, editing));
            }
        }
    }
}
