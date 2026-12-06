package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SystemDependencyGraphTest {

    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final NamespacedId C = new NamespacedId("livingrealms", "c");
    private static final List<NamespacedId> IDS = List.of(A, B, C);
    private static final List<List<NamespacedId>> PERMUTATIONS = List.of(
            List.of(A, B, C), List.of(A, C, B), List.of(B, A, C),
            List.of(B, C, A), List.of(C, A, B), List.of(C, B, A));
    private static final int EDGE_COUNT = 6;

    private static ComponentTypeRegistry catalog() {
        return new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
    }

    private static SystemAccess access(ComponentTypeRegistry catalog) {
        var empty = ArchetypeSignature.of(catalog, List.of());
        return new SystemAccess(empty, empty);
    }

    private static List<NamespacedId> ids(SystemDependencyGraph graph) {
        return graph.topologicalOrder().stream().map(SystemDescriptor::id).toList();
    }

    private static List<SystemDescriptor> descriptors(SystemAccess access, int mask) {
        var result = new ArrayList<SystemDescriptor>();
        int edge = 0;
        for (var dependent : IDS) {
            var predecessors = new HashSet<NamespacedId>();
            for (var predecessor : IDS) {
                if (!dependent.equals(predecessor)) {
                    if ((mask & (1 << edge)) != 0) {
                        predecessors.add(predecessor);
                    }
                    edge++;
                }
            }
            result.add(new SystemDescriptor(dependent, access, predecessors));
        }
        return result;
    }

    private static boolean validOrder(List<NamespacedId> order, List<SystemDescriptor> descriptors) {
        for (var descriptor : descriptors) {
            for (var predecessor : descriptor.after()) {
                if (order.indexOf(predecessor) >= order.indexOf(descriptor.id())) {
                    return false;
                }
            }
        }
        return true;
    }

    @Test
    void allThreeSystemGraphsAgreeWithIndependentPermutationOracle() {
        var catalog = catalog();
        var access = access(catalog);
        int acyclic = 0;
        int cyclic = 0;
        for (int mask = 0; mask < (1 << EDGE_COUNT); mask++) {
            var descriptors = descriptors(access, mask);
            var expected = PERMUTATIONS.stream().filter(order -> validOrder(order, descriptors)).findFirst();
            if (expected.isEmpty()) {
                assertThrows(IllegalArgumentException.class,
                        () -> SystemDependencyGraph.build(catalog, descriptors));
                cyclic++;
            } else {
                assertEquals(expected.orElseThrow(), ids(SystemDependencyGraph.build(catalog, descriptors)));
                Collections.reverse(descriptors);
                assertEquals(expected.orElseThrow(), ids(SystemDependencyGraph.build(catalog, descriptors)));
                acyclic++;
            }
        }
        assertEquals(25, acyclic);
        assertEquals(39, cyclic);
    }

    @Test
    void snapshotsAreImmutableAndEmptyGraphIsValid() {
        var catalog = catalog();
        var access = access(catalog);
        var first = new SystemDescriptor(A, access, Set.of());
        var second = new SystemDescriptor(B, access, Set.of(A));
        var input = new ArrayList<>(List.of(second, first));
        var graph = SystemDependencyGraph.build(catalog, input);
        input.clear();
        assertSame(catalog, graph.catalog());
        assertEquals(List.of(first, second), graph.topologicalOrder());
        assertThrows(UnsupportedOperationException.class, () -> graph.topologicalOrder().clear());
        assertTrue(SystemDependencyGraph.build(catalog, List.of()).topologicalOrder().isEmpty());
    }

    @Test
    void invalidRegistrationsRejectBeforeAnOrderIsPublished() {
        var catalog = catalog();
        var access = access(catalog);
        var first = new SystemDescriptor(A, access, Set.of());
        var duplicate = new SystemDescriptor(A, access, Set.of(B));
        var missing = new SystemDescriptor(B, access, Set.of(C));
        var foreign = new SystemDescriptor(C, access(catalog()), Set.of());
        assertThrows(NullPointerException.class, () -> SystemDependencyGraph.build(null, List.of()));
        assertThrows(NullPointerException.class, () -> SystemDependencyGraph.build(catalog, null));
        assertThrows(NullPointerException.class,
                () -> SystemDependencyGraph.build(catalog, Collections.singletonList(null)));
        assertThrows(IllegalArgumentException.class,
                () -> SystemDependencyGraph.build(catalog, List.of(first, duplicate)));
        assertThrows(IllegalArgumentException.class,
                () -> SystemDependencyGraph.build(catalog, List.of(first, missing)));
        assertThrows(IllegalArgumentException.class,
                () -> SystemDependencyGraph.build(catalog, List.of(first, foreign)));
    }
}
