package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;

import io.github.f000nkkk.livingrealms.platform.ui.UiAction;

import java.util.UUID;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static java.util.Objects.requireNonNull;

/** Closed client intent vocabulary; player and dimension are resolved on the server. */
public sealed interface WandUiAction extends UiAction permits WandUiAction.Simple, WandUiAction.Mode,
        WandUiAction.Type, WandUiAction.Layer, WandUiAction.Target, WandUiAction.Coordinates {

    /** Reserved UUID field for the connection-level capability announcement. */
    UUID HELLO_TICKET = new UUID(0, 0);

    enum Simple implements WandUiAction {
        OPEN, CREATE, CLEAR_SELECTION, CLEAR_TARGET, RESET_LAYERS, CLOSE, HELLO, RECOVER, HUD_OPEN, ADVANCED_OPEN
    }

    record Mode(RealmWandMode mode) implements WandUiAction {
        public Mode {
            requireNonNull(mode);
        }
    }

    record Type(NamespacedId id, boolean draft) implements WandUiAction {
        public Type {
            requireNonNull(id);
        }
    }

    /** Explicit visibility rather than a replay-sensitive toggle. */
    record Layer(NamespacedId id, boolean visible) implements WandUiAction {
        public Layer {
            requireNonNull(id);
        }
    }

    /** Both logical corners are replaced atomically; the server resolves mode and dimension. */
    record Coordinates(BlockPoint first, BlockPoint second) implements WandUiAction {
        public Coordinates {
            requireNonNull(first);
            requireNonNull(second);
        }
    }

    enum Operation {
        INSPECT, BEGIN_EDIT, CANCEL_EDIT, CONFIRM_EDIT, REFRESH, REQUEST_DELETE, DELETE, CAPTURE_SAMPLE
    }

    record Target(Operation operation, UUID id, Revision expectedRevision) implements WandUiAction {
        public Target {
            requireNonNull(operation);
            requireNonNull(id);
            requireNonNull(expectedRevision);
        }
    }
}
