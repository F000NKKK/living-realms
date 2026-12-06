package io.github.f000nkkk.livingrealms.core.ecs;

import static java.util.Objects.requireNonNull;

/** Immutable archetype-level filter scoped to one frozen component catalog. */
public final class QuerySpecification {

    private final ArchetypeSignature required;
    private final ArchetypeSignature any;
    private final ArchetypeSignature excluded;

    public QuerySpecification(ArchetypeSignature required, ArchetypeSignature any, ArchetypeSignature excluded) {
        this.required = requireNonNull(required);
        this.any = requireNonNull(any);
        this.excluded = requireNonNull(excluded);
        if (required.catalog() != any.catalog() || required.catalog() != excluded.catalog()) {
            throw new IllegalArgumentException("Query signatures must share a component catalog");
        }
        for (int i = 0; i < required.size(); i++) {
            if (excluded.contains(required.ordinalAt(i))) {
                throw new IllegalArgumentException("Required component cannot be excluded");
            }
        }
        if (any.size() != 0 && excluded.containsAll(any)) {
            throw new IllegalArgumentException("All alternative components are excluded");
        }
    }

    public ComponentTypeRegistry catalog() {
        return required.catalog();
    }

    public ArchetypeSignature required() {
        return required;
    }

    public ArchetypeSignature any() {
        return any;
    }

    public ArchetypeSignature excluded() {
        return excluded;
    }

    /** Empty any-set imposes no alternative constraint; empty required/excluded sets are unrestricted. */
    public boolean matches(ArchetypeSignature signature) {
        requireNonNull(signature);
        if (!signature.containsAll(required)) {
            return false;
        }
        for (int i = 0; i < excluded.size(); i++) {
            if (signature.contains(excluded.ordinalAt(i))) {
                return false;
            }
        }
        if (any.size() == 0) {
            return true;
        }
        for (int i = 0; i < any.size(); i++) {
            if (signature.contains(any.ordinalAt(i))) {
                return true;
            }
        }
        return false;
    }
}
