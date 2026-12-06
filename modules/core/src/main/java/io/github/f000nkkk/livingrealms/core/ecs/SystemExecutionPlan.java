package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.List;

import static java.util.Objects.requireNonNull;

/** Immutable deterministic execution waves; no system is executed by building a plan. */
public final class SystemExecutionPlan {

    private final ComponentTypeRegistry catalog;
    private final List<List<SystemDescriptor>> waves;

    private SystemExecutionPlan(ComponentTypeRegistry catalog, List<List<SystemDescriptor>> waves) {
        this.catalog = catalog;
        this.waves = waves.stream().map(List::copyOf).toList();
    }

    /**
     * Assigns each system to the earliest wave strictly after every explicit
     * predecessor and earlier conflicting system in the validated topological order.
     * Independent systems may move earlier. Waves are barriers, not thread grants.
     */
    public static SystemExecutionPlan build(SystemDependencyGraph graph) {
        requireNonNull(graph);
        var waves = new ArrayList<List<SystemDescriptor>>();
        for (var system : graph.topologicalOrder()) {
            int index = earliestWave(waves, system);
            if (index == waves.size()) {
                waves.add(new ArrayList<>());
            }
            waves.get(index).add(system);
        }
        return new SystemExecutionPlan(graph.catalog(), waves);
    }

    private static int earliestWave(List<List<SystemDescriptor>> waves, SystemDescriptor system) {
        for (int index = waves.size() - 1; index >= 0; index--) {
            for (var earlier : waves.get(index)) {
                if (system.after().contains(earlier.id()) || system.access().conflictsWith(earlier.access())) {
                    return index + 1;
                }
            }
        }
        return 0;
    }

    public ComponentTypeRegistry catalog() {
        return catalog;
    }

    /** Immutable outer and inner lists; order within a wave is deterministic. */
    public List<List<SystemDescriptor>> waves() {
        return waves;
    }
}
