package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.platform.ui.UiAction;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static java.util.Objects.requireNonNull;

/** Closed client intent vocabulary; player and dimension are resolved on the server. */
public sealed interface RealmUiAction extends UiAction permits RealmUiAction.Simple, RealmUiAction.Mode,
        RealmUiAction.Type, RealmUiAction.Layer, RealmUiAction.Target {

    enum Simple implements RealmUiAction {
        OPEN, CREATE, CLEAR_SELECTION, CLEAR_TARGET, RESET_LAYERS
    }

    record Mode(RealmWandMode mode) implements RealmUiAction {
        public Mode {
            requireNonNull(mode);
        }
    }

    record Type(NamespacedId id, boolean draft) implements RealmUiAction {
        public Type {
            requireNonNull(id);
        }
    }

    /** Explicit visibility rather than a replay-sensitive toggle. */
    record Layer(NamespacedId id, boolean visible) implements RealmUiAction {
        public Layer {
            requireNonNull(id);
        }
    }

    enum Operation {
        INSPECT, BEGIN_EDIT, CANCEL_EDIT, CONFIRM_EDIT, REFRESH, REQUEST_DELETE, DELETE
    }

    record Target(Operation operation, UUID id, Revision expectedRevision) implements RealmUiAction {
        public Target {
            requireNonNull(operation);
            requireNonNull(id);
            requireNonNull(expectedRevision);
        }
    }
}
