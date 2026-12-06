package io.github.f000nkkk.livingrealms.core.ecs;

/** Expected outcome of relocating a local entity into an existing chunk. */
public enum RelocationStatus {
    MOVED,
    UNCHANGED,
    ENTITY_NOT_FOUND,
    TARGET_FULL
}
