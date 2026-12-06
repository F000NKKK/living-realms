package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.Arrays;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class QueryExecutionTest {

    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final int BYTES = 4096;
    private static final int CAPACITY = 8;
    private static final long SENTINEL = -17L;

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(A, 1, List.of()));
        builder.register(new ComponentSchema(B, 1, List.of()));
        return builder.build(Revision.INITIAL);
    }

    private static ArchetypeSignature signature(ComponentTypeRegistry catalog, NamespacedId... ids) {
        return ArchetypeSignature.of(catalog, List.of(ids));
    }

    private static int add(EcsStorage store, ArchetypeSignature signature) {
        return store.addChunk(new ArchetypeLayout(signature), 2)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static void check(EcsStorage store, QuerySpecification query, long... expected) {
        assertEquals(expected.length, store.countMatching(query));
        long[] output = new long[expected.length + 2];
        Arrays.fill(output, SENTINEL);
        assertEquals(expected.length, store.copyMatchingHandles(query, output, 1));
        assertEquals(SENTINEL, output[0]);
        assertEquals(SENTINEL, output[output.length - 1]);
        long[] actual = Arrays.copyOfRange(output, 1, output.length - 1);
        Arrays.sort(actual);
        Arrays.sort(expected);
        assertArrayEquals(expected, actual);
    }

    @Test
    void queriesFollowLiveRowsAcrossMutationAndReclamation() {
        for (var backend : MemoryBackend.values()) {
            var catalog = catalog();
            var empty = signature(catalog);
            var a = signature(catalog, A);
            var b = signature(catalog, B);
            var ab = signature(catalog, A, B);
            var all = new QuerySpecification(empty, empty, empty);
            var onlyA = new QuerySpecification(a, empty, b);
            var either = new QuerySpecification(empty, ab, empty);
            var budget = new MemoryBudget(BYTES);
            try (var store = EcsStorage.openReclaimable(budget, backend, 1024, CAPACITY, catalog, BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                check(store, all);
                int first = add(store, a);
                int second = add(store, a);
                int third = add(store, ab);
                int fourth = add(store, empty);
                int fifth = add(store, b);
                long x = store.tryCreateLocal(first);
                long y = store.tryCreateLocal(first);
                long z = store.tryCreateLocal(second);
                long w = store.tryCreateLocal(third);
                long u = store.tryCreateLocal(fourth);
                long v = store.tryCreateLocal(fifth);
                check(store, onlyA, x, y, z);
                check(store, either, x, y, z, w, v);
                check(store, all, x, y, z, w, u, v);
                assertTrue(store.destroyLocal(x));
                check(store, onlyA, y, z);
                assertEquals(RelocationStatus.MOVED, store.relocateLocal(y, third));
                check(store, onlyA, z);
                assertTrue(store.reclaimEmptyChunk(first));
                assertTrue(store.destroyLocal(z));
                assertTrue(store.reclaimEmptyChunk(second));
                check(store, onlyA);
                check(store, all, y, w, u, v);
                long fresh = store.tryCreateLocal(add(store, a));
                check(store, onlyA, fresh);
                check(store, either, y, w, v, fresh);
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void invalidRequestsLeaveDestinationUntouched() {
        var catalog = catalog();
        var empty = signature(catalog);
        var all = new QuerySpecification(empty, empty, empty);
        var foreign = signature(catalog());
        var wrong = new QuerySpecification(foreign, foreign, foreign);
        var budget = new MemoryBudget(BYTES);
        var store = EcsStorage.open(budget, MemoryBackend.HEAP, BYTES, CAPACITY, catalog)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        try (store) {
            assertEquals(0, store.copyMatchingHandles(all, new long[0], 0));
            store.tryCreateLocal(add(store, empty));
            long[] output = {SENTINEL, SENTINEL};
            assertThrows(IndexOutOfBoundsException.class, () -> store.copyMatchingHandles(all, output, 2));
            assertThrows(IndexOutOfBoundsException.class, () -> store.copyMatchingHandles(all, output, -1));
            assertThrows(NullPointerException.class, () -> store.copyMatchingHandles(all, null, 0));
            assertThrows(NullPointerException.class, () -> store.countMatching(null));
            assertThrows(IllegalArgumentException.class, () -> store.countMatching(wrong));
            assertThrows(IllegalArgumentException.class, () -> store.copyMatchingHandles(wrong, output, 0));
            assertArrayEquals(new long[] {SENTINEL, SENTINEL}, output);
        }
        assertThrows(IllegalStateException.class, () -> store.countMatching(all));
        assertThrows(IllegalStateException.class, () -> store.copyMatchingHandles(all, new long[1], 0));
    }
}
