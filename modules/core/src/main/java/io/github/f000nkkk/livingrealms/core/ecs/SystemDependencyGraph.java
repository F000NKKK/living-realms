package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.PriorityQueue;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Immutable validated explicit dependency graph; construction is a cold configuration operation. */
public final class SystemDependencyGraph {

    private final ComponentTypeRegistry catalog;
    private final List<SystemDescriptor> order;

    private SystemDependencyGraph(ComponentTypeRegistry catalog, List<SystemDescriptor> order) {
        this.catalog = catalog;
        this.order = List.copyOf(order);
    }

    /**
     * Validates trusted system registrations and computes the lexicographically
     * smallest topological ordering using canonical namespaced IDs as tie breakers.
     * Duplicate IDs, missing dependencies, foreign catalogs and cycles reject.
     */
    public static SystemDependencyGraph build(ComponentTypeRegistry catalog, List<SystemDescriptor> descriptors) {
        requireNonNull(catalog);
        var stable = List.copyOf(descriptors);
        var byId = new HashMap<NamespacedId, SystemDescriptor>();
        var remaining = new HashMap<NamespacedId, Integer>();
        var successors = new HashMap<NamespacedId, List<NamespacedId>>();
        for (var descriptor : stable) {
            if (descriptor.access().catalog() != catalog) {
                throw new IllegalArgumentException("Foreign system component catalog");
            }
            var id = descriptor.id();
            if (byId.putIfAbsent(id, descriptor) != null) {
                throw new IllegalArgumentException("Duplicate system ID: " + id);
            }
            remaining.put(id, descriptor.after().size());
            successors.put(id, new ArrayList<>());
        }
        var ready = new PriorityQueue<NamespacedId>();
        for (var descriptor : stable) {
            if (descriptor.after().isEmpty()) {
                ready.add(descriptor.id());
            }
            for (var predecessor : descriptor.after()) {
                if (!byId.containsKey(predecessor)) {
                    throw new IllegalArgumentException("Missing system dependency: " + predecessor);
                }
                successors.get(predecessor).add(descriptor.id());
            }
        }
        var order = new ArrayList<SystemDescriptor>(stable.size());
        while (!ready.isEmpty()) {
            var id = ready.remove();
            order.add(byId.get(id));
            for (var successor : successors.get(id)) {
                int count = remaining.get(successor) - 1;
                remaining.put(successor, count);
                if (count == 0) {
                    ready.add(successor);
                }
            }
        }
        if (order.size() != stable.size()) {
            throw new IllegalArgumentException("Cyclic system dependencies");
        }
        return new SystemDependencyGraph(catalog, order);
    }

    public ComponentTypeRegistry catalog() {
        return catalog;
    }

    /** Immutable order; each explicit predecessor appears before its dependents. */
    public List<SystemDescriptor> topologicalOrder() {
        return order;
    }
}
