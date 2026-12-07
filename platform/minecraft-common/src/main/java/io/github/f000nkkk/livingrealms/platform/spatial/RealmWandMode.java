package io.github.f000nkkk.livingrealms.platform.spatial;

/** Initial interaction modes; destructive actions remain explicit revision-checked commands. */
public enum RealmWandMode {
    CREATE, VIEW, EDIT;

    /** Stable interaction order, independent of enum declaration order. */
    public RealmWandMode next() {
        return switch (this) {
            case CREATE -> VIEW;
            case VIEW -> EDIT;
            case EDIT -> CREATE;
        };
    }

    public boolean selectsCorners() {
        return this != VIEW;
    }
}
