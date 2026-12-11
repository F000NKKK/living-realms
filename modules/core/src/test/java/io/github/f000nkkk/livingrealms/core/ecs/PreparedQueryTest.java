package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PreparedQueryTest {

    private static final NamespacedId TAG = new NamespacedId("livingrealms", "tag");
    private static final int BYTES = 4096;
    private static final long SENTINEL = -17L;

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(TAG, 1, List.of()));
        return builder.build(Revision.INITIAL);
    }

    private static int add(EcsStorage store, ArchetypeSignature signature) {
        return store.addChunk(new ArchetypeLayout(signature), 2)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static void check(EcsStorage store, QuerySpecification spec, PreparedQuery plan, long... expected) {
        assertEquals(expected.length, plan.count());
        assertEquals(store.countMatching(spec), plan.count());
        long[] output = new long[expected.length + 2];
        Arrays.fill(output, SENTINEL);
        assertEquals(expected.length, plan.copyHandles(output, 1));
        assertEquals(SENTINEL, output[0]);
        assertEquals(SENTINEL, output[output.length - 1]);
        long[] actual = Arrays.copyOfRange(output, 1, output.length - 1);
        Arrays.sort(actual);
        Arrays.sort(expected);
        assertArrayEquals(expected, actual);
    }

    @Test
    void planRefreshesMembershipButReadsCurrentOccupancy() {
        for (var backend : MemoryBackend.values()) {
            var catalog = catalog();
            var empty = ArchetypeSignature.of(catalog, List.of());
            var tag = ArchetypeSignature.of(catalog, List.of(TAG));
            var spec = new QuerySpecification(tag, empty, empty);
            var budget = new MemoryBudget(BYTES);
            try (var store = EcsStorage.openReclaimable(budget, backend, 1024, 8, catalog, BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                var plan = store.prepareQuery(spec);
                check(store, spec, plan);
                int first = add(store, tag);
                int second = add(store, empty);
                check(store, spec, plan);
                long before = store.queryRevision();
                long x = store.tryCreateLocal(first);
                long y = store.tryCreateLocal(first);
                check(store, spec, plan, x, y);
                assertEquals(RelocationStatus.MOVED, store.relocateLocal(x, second));
                assertEquals(before, store.queryRevision());
                check(store, spec, plan, y);
                assertTrue(store.destroyLocal(y));
                check(store, spec, plan);
                assertEquals(before, store.queryRevision());
                assertTrue(store.reclaimEmptyChunk(first));
                check(store, spec, plan);
                long z = store.tryCreateLocal(add(store, tag));
                check(store, spec, plan, z);
                assertEquals(RelocationStatus.MOVED, store.relocateLocal(x,
                        EntityLocationIndex.chunkId(store.locationOf(z))));
                check(store, spec, plan, x, z);
                long[] output = {SENTINEL};
                assertThrows(IndexOutOfBoundsException.class, () -> plan.copyHandles(output, 0));
                assertThrows(IndexOutOfBoundsException.class, () -> plan.copyHandles(output, -1));
                assertThrows(NullPointerException.class, () -> plan.copyHandles(null, 0));
                assertArrayEquals(new long[] {SENTINEL}, output);
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void plansAreStorageBoundAndOwnerConfinedEvenOnCacheHit() throws InterruptedException {
        var catalog = catalog();
        var empty = ArchetypeSignature.of(catalog, List.of());
        var spec = new QuerySpecification(empty, empty, empty);
        var foreign = ArchetypeSignature.of(catalog(), List.of());
        var wrong = new QuerySpecification(foreign, foreign, foreign);
        var budget = new MemoryBudget(BYTES);
        var first = EcsStorage.open(budget, MemoryBackend.HEAP, 1024, 4, catalog)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        PreparedQuery plan;
        try (first; var second = EcsStorage.open(budget, MemoryBackend.HEAP, 1024, 4, catalog)
                .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            plan = first.prepareQuery(spec);
            var other = second.prepareQuery(spec);
            first.tryCreateLocal(add(first, empty));
            assertEquals(1, plan.count());
            assertEquals(0, other.count());
            assertThrows(IllegalArgumentException.class, () -> first.prepareQuery(wrong));
            assertThrows(NullPointerException.class, () -> first.prepareQuery(null));
            assertThrows(NullPointerException.class, () -> first.prepareQuery(spec, null));
            var failure = new AtomicReference<Throwable>();
            Thread thread = new Thread(() -> {
                try {
                    plan.count();
                } catch (Throwable error) {
                    failure.set(error);
                }
            });
            thread.start();
            thread.join();
            assertInstanceOf(WrongThreadException.class, failure.get());
        }
        assertThrows(IllegalStateException.class, plan::count);
        assertThrows(IllegalStateException.class, () -> plan.copyHandles(new long[1], 0));
        assertThrows(IllegalStateException.class, () -> first.prepareQuery(spec));
        assertEquals(0, budget.reservedBytes());
    }
}
