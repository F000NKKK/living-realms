package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Scale correctness, not a wall-clock benchmark. */
final class PreparedQueryScaleTest {

    private static final int ENTITIES = 100_000;
    private static final int CHUNK_CAPACITY = 128;
    private static final int REGISTRY_BYTES = 8 * 1024 * 1024;
    private static final int TOTAL_BYTES = 16 * 1024 * 1024;
    private static final NamespacedId TAG = new NamespacedId("livingrealms", "selected");

    @Test
    void cachedQuerySelectsHalfOfOneHundredThousandEntities() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(TAG, 1, List.of()));
        var catalog = builder.build(Revision.INITIAL);
        var empty = ArchetypeSignature.of(catalog, List.of());
        var tagged = ArchetypeSignature.of(catalog, List.of(TAG));
        var plainLayout = new ArchetypeLayout(empty);
        var taggedLayout = new ArchetypeLayout(tagged);
        var spec = new QuerySpecification(tagged, empty, empty);
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(TOTAL_BYTES);
            try (var store = EcsStorage.openReclaimable(budget, backend, REGISTRY_BYTES, ENTITIES,
                    catalog, TOTAL_BYTES).unwrapOrElse(error -> { throw new AssertionError(error); })) {
                var plan = store.prepareQuery(spec);
                assertEquals(0, plan.count());
                for (int i = 0; i < ENTITIES; i++) {
                    long handle = store.tryCreateLocal(i % 2 == 0 ? taggedLayout : plainLayout, CHUNK_CAPACITY)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    assertNotEquals(GenerationalSlots.NO_HANDLE, handle);
                }
                assertEquals(ENTITIES, store.size());
                long[] selected = new long[ENTITIES / 2];
                assertEquals(selected.length, plan.count());
                assertEquals(selected.length, plan.copyHandles(selected, 0));
                var seen = new java.util.BitSet(ENTITIES);
                for (long handle : selected) {
                    assertTrue(store.hasComponent(handle, 0));
                    int slot = (int) handle;
                    assertTrue(!seen.get(slot));
                    seen.set(slot);
                }
                assertEquals(selected.length, seen.cardinality());
                assertEquals(selected.length, store.countMatching(spec));
                for (long handle : selected) {
                    assertTrue(store.destroyLocal(handle));
                }
                assertEquals(0, plan.count());
                assertEquals(ENTITIES / 2, store.size());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
