package io.github.f000nkkk.livingrealms.platform.spatial;

/** Initial interaction modes; destructive actions remain explicit revision-checked commands. */
public enum RealmWandMode {
    CREATE, VIEW, EDIT;

    public boolean selectsCorners() {
        return this != VIEW;
    }
}
