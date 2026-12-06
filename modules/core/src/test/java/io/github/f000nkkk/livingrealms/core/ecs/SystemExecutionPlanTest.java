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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SystemExecutionPlanTest {

    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final NamespacedId C = new NamespacedId("livingrealms", "c");
    private static final NamespacedId X = new NamespacedId("livingrealms", "x");
    private static final NamespacedId Y = new NamespacedId("livingrealms", "y");
    private static final List<NamespacedId> IDS = List.of(A, B, C);
    private static final int NONE = 0;
    private static final int READ = 1;
    private static final int WRITE = 2;
    private static final int ACCESS_MODES = 3;
    private static final int FORWARD_EDGE_COUNT = 3;

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(X, 1, List.of()));
        builder.register(new ComponentSchema(Y, 1, List.of()));
        return builder.build(Revision.INITIAL);
    }

    private static SystemAccess access(ComponentTypeRegistry catalog, int mode, NamespacedId component) {
        var empty = ArchetypeSignature.of(catalog, List.of());
        var member = ArchetypeSignature.of(catalog, List.of(component));
        return new SystemAccess(mode == READ ? member : empty, mode == WRITE ? member : empty);
    }

    private static SystemExecutionPlan plan(ComponentTypeRegistry catalog, List<SystemDescriptor> systems) {
        return SystemExecutionPlan.build(SystemDependencyGraph.build(catalog, systems));
    }

    private static List<List<NamespacedId>> ids(SystemExecutionPlan plan) {
        return plan.waves().stream().map(wave -> wave.stream().map(SystemDescriptor::id).toList()).toList();
    }

    @Test
    void independentSystemsFillEarlierWavesWithoutReorderingConflicts() {
        var catalog = catalog();
        var a = new SystemDescriptor(A, access(catalog, WRITE, X), Set.of());
        var b = new SystemDescriptor(B, access(catalog, READ, X), Set.of());
        var c = new SystemDescriptor(C, access(catalog, WRITE, Y), Set.of());
        var plan = plan(catalog, List.of(c, b, a));
        assertEquals(List.of(List.of(a, c), List.of(b)), plan.waves());
        assertSame(catalog, plan.catalog());
        assertThrows(UnsupportedOperationException.class, () -> plan.waves().clear());
        assertThrows(UnsupportedOperationException.class, () -> plan.waves().getFirst().clear());
    }

    @Test
    void dependencyOrderOverridesLexicalOrderAndDoesNotRequireSharedComponents() {
        var catalog = catalog();
        var read = access(catalog, READ, X);
        var a = new SystemDescriptor(A, read, Set.of(C));
        var b = new SystemDescriptor(B, read, Set.of());
        var c = new SystemDescriptor(C, read, Set.of());
        assertEquals(List.of(List.of(B, C), List.of(A)), ids(plan(catalog, List.of(a, b, c))));
        assertTrue(plan(catalog, List.of()).waves().isEmpty());
        assertThrows(NullPointerException.class, () -> SystemExecutionPlan.build(null));
    }

    @Test
    void allForwardDependencyAndAccessCombinationsAgreeWithIndependentOracle() {
        var catalog = catalog();
        for (int a = NONE; a < ACCESS_MODES; a++) {
            for (int b = NONE; b < ACCESS_MODES; b++) {
                for (int c = NONE; c < ACCESS_MODES; c++) {
                    int[] modes = {a, b, c};
                    for (int mask = 0; mask < (1 << FORWARD_EDGE_COUNT); mask++) {
                        verify(catalog, modes, mask);
                    }
                }
            }
        }
    }

    private static void verify(ComponentTypeRegistry catalog, int[] modes, int mask) {
        var systems = new ArrayList<SystemDescriptor>();
        int[] expected = new int[IDS.size()];
        int edge = 0;
        for (int i = 0; i < IDS.size(); i++) {
            var after = new HashSet<NamespacedId>();
            for (int j = 0; j < i; j++) {
                boolean dependency = (mask & (1 << edge++)) != 0;
                if (dependency) {
                    after.add(IDS.get(j));
                }
                boolean conflict = modes[i] != NONE && modes[j] != NONE
                        && (modes[i] == WRITE || modes[j] == WRITE);
                if (dependency || conflict) {
                    expected[i] = Math.max(expected[i], expected[j] + 1);
                }
            }
            systems.add(new SystemDescriptor(IDS.get(i), access(catalog, modes[i], X), after));
        }
        var actual = plan(catalog, systems);
        var seen = new HashSet<NamespacedId>();
        for (int wave = 0; wave < actual.waves().size(); wave++) {
            var group = actual.waves().get(wave);
            assertFalse(group.isEmpty());
            for (var system : group) {
                assertTrue(seen.add(system.id()));
                assertEquals(expected[IDS.indexOf(system.id())], wave);
                for (var other : group) {
                    if (other != system) {
                        assertFalse(system.access().conflictsWith(other.access()));
                        assertFalse(system.after().contains(other.id()));
                    }
                }
            }
        }
        assertEquals(Set.copyOf(IDS), seen);
        Collections.reverse(systems);
        assertEquals(ids(actual), ids(plan(catalog, systems)));
    }
}
