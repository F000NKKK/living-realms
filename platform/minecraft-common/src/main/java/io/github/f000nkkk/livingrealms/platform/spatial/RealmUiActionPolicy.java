package io.github.f000nkkk.livingrealms.platform.spatial;

import static java.util.Objects.requireNonNull;

/** Preliminary command-independent mode gate; world authorization is still required. */
public final class RealmUiActionPolicy {

    private RealmUiActionPolicy() {}

    public static boolean allows(RealmWandMode mode, RealmUiAction action) {
        requireNonNull(mode);
        return switch (requireNonNull(action)) {
            case RealmUiAction.Simple simple -> switch (simple) {
                case OPEN, RESET_LAYERS -> true;
                case CREATE, CLEAR_SELECTION -> mode == RealmWandMode.CREATE;
                case CLEAR_TARGET -> mode != RealmWandMode.CREATE;
            };
            case RealmUiAction.Mode ignored -> true;
            case RealmUiAction.Type type -> mode == (type.draft() ? RealmWandMode.EDIT : RealmWandMode.CREATE);
            case RealmUiAction.Layer ignored -> true;
            case RealmUiAction.Target target -> switch (target.operation()) {
                case INSPECT -> mode != RealmWandMode.CREATE;
                case BEGIN_EDIT, CANCEL_EDIT, CONFIRM_EDIT -> mode == RealmWandMode.EDIT;
                case REFRESH -> mode == RealmWandMode.VIEW;
                // Not enabled until a single-use server confirmation is available.
                case REQUEST_DELETE, DELETE -> false;
            };
        };
    }

    /** The expected target is server-owned; the packet cannot select a different zone. */
    public static boolean matches(RealmZoneTargets.Target current, RealmUiAction.Target action) {
        requireNonNull(current);
        requireNonNull(action);
        return current.id().equals(action.id()) && current.revision().equals(action.expectedRevision());
    }
}
