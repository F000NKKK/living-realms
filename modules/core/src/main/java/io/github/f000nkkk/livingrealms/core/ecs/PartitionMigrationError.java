package io.github.f000nkkk.livingrealms.core.ecs;

/** Expected owner-local cross-partition migration rejections. */
public enum PartitionMigrationError {
    SOURCE_NOT_FOUND,
    DESTINATION_NOT_FOUND,
    SAME_PARTITION,
    INCOMPATIBLE_CATALOG,
    DESTINATION_FULL,
    DESTINATION_DRAINING,
    DESTINATION_ALLOCATION_REJECTED
}
