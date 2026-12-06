package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

/** Owner-local, constant-entry cache of immutable schema metadata, never of rows or chunks. */
final class ArchetypeTransitionCache {

    private record Toggle(ArchetypeSignature source, int component, ArchetypeLayout target) {}

    private Toggle lastToggle;
    private ArchetypeTransition lastPlan;

    /** Only callers that already validated the component ordinal and need a membership change. */
    ArchetypeLayout toggledLayout(ArchetypeSignature source, int component) {
        var cached = lastToggle;
        if (cached != null && cached.component() == component && cached.source().equals(source)) {
            return cached.target();
        }
        var catalog = source.catalog();
        var ids = new ArrayList<NamespacedId>();
        for (int i = 0; i < source.size(); i++) {
            int ordinal = source.ordinalAt(i);
            if (ordinal != component) {
                ids.add(catalog.at(ordinal).schema().id());
            }
        }
        if (!source.contains(component)) {
            ids.add(catalog.at(component).schema().id());
        }
        var target = new ArchetypeLayout(ArchetypeSignature.of(catalog, ids));
        lastToggle = new Toggle(source, component, target);
        return target;
    }

    /** Layout is deterministic for each signature in a frozen catalog. */
    ArchetypeTransition plan(ArchetypeLayout source, ArchetypeLayout target) {
        var cached = lastPlan;
        if (cached != null && cached.source().signature().equals(source.signature())
                && cached.target().signature().equals(target.signature())) {
            return cached;
        }
        var created = ArchetypeTransition.plan(source, target);
        lastPlan = created;
        return created;
    }
}
