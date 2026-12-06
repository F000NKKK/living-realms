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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class ChunkDirectoryTest {

    @Test
    void directoryBoundsActiveMembershipAndNeverReusesIds() {
        assertThrows(IllegalArgumentException.class, () -> new ChunkDirectory<>(0));
        var directory = new ChunkDirectory<String>(2);
        assertEquals(0, directory.nextId());
        directory.add("a");
        directory.add("b");
        assertFalse(directory.canAdd());
        assertThrows(IllegalStateException.class, directory::nextId);
        assertEquals("a", directory.require(0));
        assertEquals(2, directory.size());
        directory.remove(0);
        assertNull(directory.find(0));
        assertThrows(IllegalArgumentException.class, () -> directory.require(0));
        assertThrows(IndexOutOfBoundsException.class, () -> directory.require(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> directory.require(2));
        assertTrue(directory.canAdd());
        assertThrows(NullPointerException.class, () -> directory.add(null));
        assertEquals(2, directory.nextId());
        directory.add("c");
        assertEquals("c", directory.require(2));
        assertEquals(2, directory.values().size());
        directory.clear();
        assertEquals(0, directory.size());
        assertEquals(3, directory.nextId());
    }

    @Test
    void membershipRevisionTracksOnlySuccessfulDirectoryChanges() {
        var directory = new ChunkDirectory<String>(2);
        assertEquals(0L, directory.revision());
        directory.clear();
        directory.remove(0);
        assertEquals(0L, directory.revision());
        assertThrows(NullPointerException.class, () -> directory.add(null));
        assertEquals(0L, directory.revision());
        directory.add("match");
        directory.add("other");
        assertEquals(2L, directory.revision());
        assertThrows(IllegalStateException.class, () -> directory.add("overflow"));
        assertEquals(2L, directory.revision());
        assertArrayEquals(new int[] {0}, directory.matchingIds("match"::equals));
        assertArrayEquals(new int[0], directory.matchingIds("absent"::equals));
        int[] all = directory.matchingIds(value -> true);
        Arrays.sort(all);
        assertArrayEquals(new int[] {0, 1}, all);
        directory.remove(0);
        assertEquals(3L, directory.revision());
        directory.remove(0);
        assertEquals(3L, directory.revision());
        directory.add("match");
        assertEquals(4L, directory.revision());
        assertArrayEquals(new int[] {2}, directory.matchingIds("match"::equals));
        directory.clear();
        assertEquals(5L, directory.revision());
        directory.clear();
        assertEquals(5L, directory.revision());
    }

    @Test
    void hotLookupCacheNeverRetainsRemovedValuesOrMasksFutureIds() {
        var directory = new ChunkDirectory<String>(3, 128);
        assertNull(directory.find(-1));
        assertNull(directory.find(128));
        directory.add("first");
        directory.add("second");
        assertEquals("first", directory.require(128));
        assertEquals("first", directory.require(128));
        directory.remove(129);
        assertEquals("first", directory.require(128));
        assertNull(directory.find(129));
        directory.remove(128);
        assertNull(directory.find(-1));
        assertNull(directory.find(128));
        assertThrows(IllegalArgumentException.class, () -> directory.require(128));
        directory.add("third");
        assertEquals("third", directory.require(130));
        assertEquals("third", directory.require(130));
        directory.clear();
        assertNull(directory.find(-1));
        assertNull(directory.find(130));
        assertThrows(IllegalArgumentException.class, () -> directory.require(130));
        directory.add("fourth");
        assertEquals("fourth", directory.require(131));
        directory.clear();
    }

    @Test
    void exhaustedIdentitySpaceRejectsEvenAfterReclamation() {
        var directory = new ChunkDirectory<String>(1, Integer.MAX_VALUE);
        assertEquals(Integer.MAX_VALUE, directory.nextId());
        directory.add("last");
        directory.remove(Integer.MAX_VALUE);
        assertEquals(0, directory.size());
        assertFalse(directory.canAdd());
        assertThrows(IllegalStateException.class, directory::nextId);
    }

    @Test
    void freeIndexRemovesFullAndAvailableChunksAndEmptyGroups() {
        var catalog = new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
        var signature = ArchetypeSignature.of(catalog, List.of());
        var index = new FreeChunkIndex();
        index.register(signature);
        index.register(signature);
        index.markFull(0);
        index.remove(0);
        assertEquals(1, index.firstAvailable(signature));
        index.remove(1);
        assertEquals(FreeChunkIndex.ABSENT, index.firstAvailable(signature));
        index.register(signature);
        assertEquals(2, index.firstAvailable(signature));
        index.clear();
        assertEquals(FreeChunkIndex.ABSENT, index.firstAvailable(signature));
    }

    @Test
    void repeatedChunkChurnRemainsWithinActiveLimitAndBudget() {
        var catalog = new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
        var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of()));
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(128);
            try (var store = EcsStorage.openReclaimable(budget, backend, 64, 2, catalog, 128)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                for (int round = 0; round < 200; round++) {
                    int first = store.addChunk(layout, 1).unwrapOrElse(error -> { throw new AssertionError(error); });
                    int second = store.addChunk(layout, 1).unwrapOrElse(error -> { throw new AssertionError(error); });
                    assertEquals(2 * round, first);
                    assertEquals(first + 1, second);
                    assertTrue(store.addChunk(layout, 1).isErr());
                    assertEquals(2, store.chunkCount());
                    long entity = store.tryCreateLocal(layout, 1)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    assertEquals(EntityLocationIndex.pack(second, 0), store.locationOf(entity));
                    assertTrue(store.destroyLocal(entity));
                    assertTrue(store.reclaimEmptyChunk(first));
                    assertTrue(store.reclaimEmptyChunk(second));
                    assertFalse(store.reclaimEmptyChunk(first));
                    assertThrows(IllegalArgumentException.class, () -> store.tryCreateLocal(first));
                    assertEquals(0, store.chunkCount());
                    assertEquals(64, budget.reservedBytes());
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
