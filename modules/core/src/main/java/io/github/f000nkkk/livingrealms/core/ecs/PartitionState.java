package io.github.f000nkkk.livingrealms.core.ecs;

/** State of a registered partition identity. A closed store returns to REGISTERED. */
public enum PartitionState {
    REGISTERED,
    ACTIVE,
    DRAINING
}
