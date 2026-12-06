package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.Arrays;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Canonical set of component ordinals scoped to one immutable catalog instance. */
public final class ArchetypeSignature {

    private final ComponentTypeRegistry catalog;
    private final int[] ordinals;

    private ArchetypeSignature(ComponentTypeRegistry catalog, int[] ordinals) {
        this.catalog = catalog;
        this.ordinals = ordinals;
    }

    /** Duplicate IDs collapse to one membership; unknown IDs are invalid trusted configuration. */
    public static ArchetypeSignature of(ComponentTypeRegistry catalog, List<NamespacedId> ids) {
        requireNonNull(catalog);
        int[] ordinals = List.copyOf(ids).stream()
                .mapToInt(id -> catalog.find(id).unwrapOrElse(() -> {
                    throw new IllegalArgumentException("Unknown component: " + id);
                }).ordinal())
                .distinct()
                .sorted()
                .toArray();
        return new ArchetypeSignature(catalog, ordinals);
    }

    public ComponentTypeRegistry catalog() {
        return catalog;
    }

    public int size() {
        return ordinals.length;
    }

    public int ordinalAt(int index) {
        return ordinals[index];
    }

    public boolean contains(int ordinal) {
        return Arrays.binarySearch(ordinals, ordinal) >= 0;
    }

    public boolean containsAll(ArchetypeSignature required) {
        requireNonNull(required);
        if (catalog != required.catalog) {
            return false;
        }
        for (int ordinal : required.ordinals) {
            if (!contains(ordinal)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ArchetypeSignature signature
                && catalog == signature.catalog
                && Arrays.equals(ordinals, signature.ordinals);
    }

    @Override
    public int hashCode() {
        return 31 * System.identityHashCode(catalog) + Arrays.hashCode(ordinals);
    }
}
