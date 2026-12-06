package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class FreeChunkIndexTest {

    private static final NamespacedId TAG = new NamespacedId("livingrealms", "tag");
    private static final int BYTES = 1024;

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(TAG, 1, List.of()));
        return builder.build(Revision.INITIAL);
    }

    @Test
    void intrusiveListsSupportHeadMiddleTailAndIdempotentTransitions() {
        var catalog = catalog();
        var a = ArchetypeSignature.of(catalog, List.of(TAG));
        var b = ArchetypeSignature.of(catalog, List.of());
        var index = new FreeChunkIndex();
        assertEquals(FreeChunkIndex.ABSENT, index.firstAvailable(a));
        index.register(a); // 0
        index.register(b); // 1
        index.register(a); // 2
        index.register(a); // 3
        assertEquals(3, index.firstAvailable(a));
        assertEquals(1, index.firstAvailable(b));
        index.markFull(2); // middle
        index.markFull(2);
        index.markFull(3); // head
        assertEquals(0, index.firstAvailable(a));
        index.markAvailable(2);
        index.markAvailable(2);
        assertEquals(2, index.firstAvailable(a));
        index.markFull(0); // tail
        assertEquals(2, index.firstAvailable(a));
        index.markFull(2);
        assertEquals(FreeChunkIndex.ABSENT, index.firstAvailable(a));
        index.markAvailable(0);
        index.markAvailable(3);
        assertEquals(3, index.firstAvailable(a));
        index.markFull(3);
        assertEquals(0, index.firstAvailable(a));
        index.markFull(0);
        index.markFull(1);
        assertEquals(FreeChunkIndex.ABSENT, index.firstAvailable(a));
        assertEquals(FreeChunkIndex.ABSENT, index.firstAvailable(b));
        index.markAvailable(1);
        assertEquals(1, index.firstAvailable(b));
    }

    @Test
    void explicitAndAutomaticCreationShareOccupancyIndex() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(BYTES);
            var catalog = catalog();
            var tagged = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(TAG)));
            var empty = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of()));
            try (var store = EcsStorage.open(budget, backend, BYTES, 8, catalog)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                store.addChunk(tagged, 2);
                store.addChunk(empty, 2);
                store.addChunk(tagged, 2);
                long a = store.tryCreateLocal(0);
                long b = store.tryCreateLocal(0);
                long c = store.tryCreateLocal(2);
                long d = store.tryCreateLocal(tagged, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(EntityLocationIndex.pack(2, 1), store.locationOf(d));
                long e = store.tryCreateLocal(tagged, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(EntityLocationIndex.pack(3, 0), store.locationOf(e));
                assertEquals(4, store.chunkCount());
                assertTrue(store.destroyLocal(a));
                assertTrue(store.destroyLocal(b));
                long f = store.tryCreateLocal(tagged, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(EntityLocationIndex.pack(0, 0), store.locationOf(f));
                assertTrue(store.destroyLocal(c));
                long g = store.tryCreateLocal(tagged, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(EntityLocationIndex.pack(2, 1), store.locationOf(g));
                long h = store.tryCreateLocal(empty, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(EntityLocationIndex.pack(1, 0), store.locationOf(h));
                assertEquals(4, store.chunkCount());
                assertEquals(5, store.size());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
