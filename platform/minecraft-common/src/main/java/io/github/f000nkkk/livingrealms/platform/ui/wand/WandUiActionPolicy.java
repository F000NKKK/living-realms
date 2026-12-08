package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmZoneTargets;

import static java.util.Objects.requireNonNull;

/** Preliminary command-independent mode gate; world authorization is still required. */
public final class WandUiActionPolicy {

    private WandUiActionPolicy() {}

    public static boolean allows(RealmWandMode mode, WandUiAction action) {
        requireNonNull(mode);
        return switch (requireNonNull(action)) {
            case WandUiAction.Simple simple -> switch (simple) {
                case OPEN, RESET_LAYERS -> true;
                case CLOSE, HELLO, RECOVER, HUD_OPEN, ADVANCED_OPEN -> false; // Lifecycle messages bypass domain action dispatch.
                case CREATE, CLEAR_SELECTION -> mode == RealmWandMode.CREATE;
                case CLEAR_TARGET -> mode != RealmWandMode.CREATE;
            };
            case WandUiAction.Mode ignored -> true;
            case WandUiAction.Type type -> mode == (type.draft() ? RealmWandMode.EDIT : RealmWandMode.CREATE);
            case WandUiAction.Layer ignored -> true;
            case WandUiAction.Coordinates ignored -> mode != RealmWandMode.VIEW;
            case WandUiAction.Target target -> switch (target.operation()) {
                case INSPECT -> mode != RealmWandMode.CREATE;
                case BEGIN_EDIT, CANCEL_EDIT, CONFIRM_EDIT -> mode == RealmWandMode.EDIT;
                case REFRESH, REQUEST_DELETE, DELETE, CAPTURE_SAMPLE -> mode == RealmWandMode.VIEW;
            };
        };
    }

    /** The expected target is server-owned; the packet cannot select a different zone. */
    public static boolean matches(RealmZoneTargets.Target current, WandUiAction.Target action) {
        requireNonNull(current);
        requireNonNull(action);
        return current.id().equals(action.id()) && current.revision().equals(action.expectedRevision());
    }
}
