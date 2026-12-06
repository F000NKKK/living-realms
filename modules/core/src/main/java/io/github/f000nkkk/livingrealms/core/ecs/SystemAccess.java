package io.github.f000nkkk.livingrealms.core.ecs;

import static java.util.Objects.requireNonNull;

/**
 * Immutable component access declaration for one frozen catalog. A write grants
 * read access too. Conflicts are conservative across all entities in a storage.
 */
public record SystemAccess(ArchetypeSignature reads, ArchetypeSignature writes) {

    public SystemAccess {
        requireNonNull(reads);
        requireNonNull(writes);
        if (reads.catalog() != writes.catalog()) {
            throw new IllegalArgumentException("System access signatures must share a component catalog");
        }
    }

    public ComponentTypeRegistry catalog() {
        return reads.catalog();
    }

    public boolean canRead(int component) {
        catalog().at(component);
        return reads.contains(component) || writes.contains(component);
    }

    public boolean canWrite(int component) {
        catalog().at(component);
        return writes.contains(component);
    }

    /**
     * Read/read is compatible; any shared component with a writer conflicts.
     * Different filters do not prove disjointness. Cross-catalog comparisons reject.
     */
    public boolean conflictsWith(SystemAccess other) {
        requireNonNull(other);
        if (catalog() != other.catalog()) {
            throw new IllegalArgumentException("Foreign component catalog");
        }
        return intersects(writes, other.reads)
                || intersects(writes, other.writes)
                || intersects(reads, other.writes);
    }

    /** Null denotes ordinary owner operations outside a scheduled callback. */
    static void requireRead(SystemAccess access, int component) {
        if (access != null && !access.canRead(component)) {
            throw new IllegalStateException("Undeclared component read: " + component);
        }
    }

    static void requireWrite(SystemAccess access, int component) {
        if (access != null && !access.canWrite(component)) {
            throw new IllegalStateException("Undeclared component write: " + component);
        }
    }

    private static boolean intersects(ArchetypeSignature left, ArchetypeSignature right) {
        for (int i = 0; i < left.size(); i++) {
            if (right.contains(left.ordinalAt(i))) {
                return true;
            }
        }
        return false;
    }
}
