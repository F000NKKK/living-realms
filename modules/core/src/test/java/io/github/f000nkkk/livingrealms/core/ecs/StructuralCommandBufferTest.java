package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class StructuralCommandBufferTest {

    private static final NamespacedId TAG = new NamespacedId("livingrealms", "tag");
    private static final int BUDGET = 4096;
    private static final int COMMAND_BYTES = 256;
    private static final int CAPACITY = 5;

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(TAG, 1, List.of()));
        return builder.build(Revision.INITIAL);
    }

    @Test
    void deferredPlaybackPreservesFifoAcrossWrapAndGenerationalReuse() {
        for (var backend : MemoryBackend.values()) {
            var catalog = catalog();
            var empty = ArchetypeSignature.of(catalog, List.of());
            var tag = ArchetypeSignature.of(catalog, List.of(TAG));
            var plain = new ArchetypeLayout(empty);
            var budget = new MemoryBudget(BUDGET);
            try (var scope = new MemoryScope(budget, backend);
                    var store = EcsStorage.openReclaimable(budget, backend, 1024, 8, catalog, BUDGET)
                            .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                var arena = scope.allocateArena(COMMAND_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertTrue(store.allocateCommandBuffer(arena, 0).isErr());
                assertTrue(store.allocateCommandBuffer(arena, COMMAND_BYTES).isErr());
                assertEquals(0, arena.usedBytes());
                var commands = store.allocateCommandBuffer(arena, CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(CAPACITY, commands.capacity());
                assertEquals(CAPACITY * (Long.BYTES + 2 * Integer.BYTES + Byte.BYTES), arena.usedBytes());
                long a = store.tryCreateLocal(plain, 2).unwrapOrElse(error -> { throw new AssertionError(error); });
                long b = store.tryCreateLocal(plain, 2).unwrapOrElse(error -> { throw new AssertionError(error); });
                var plan = store.prepareQuery(new QuerySpecification(empty, empty, empty));
                plan.forEachChunk(chunk -> {
                    assertTrue(commands.tryAdd(a, 0, 2));
                    assertTrue(commands.tryAdd(a, 0, 2));
                    assertTrue(commands.tryRemove(a, 0, 2));
                    assertTrue(commands.tryDestroy(b));
                    assertTrue(commands.tryAdd(b, 0, 2));
                    assertFalse(commands.tryDestroy(a));
                    assertFalse(commands.tryRemove(a, 0, 2));
                    assertThrows(IllegalStateException.class, () -> commands.flush(0));
                    assertEquals(CAPACITY, commands.size());
                    assertEquals(2, store.size());
                    assertFalse(store.hasComponent(a, 0));
                });
                assertThrows(IllegalArgumentException.class, () -> commands.flush(-1));
                assertThrows(IndexOutOfBoundsException.class, () -> commands.tryAdd(a, 1, 2));
                assertThrows(IllegalArgumentException.class, () -> commands.tryRemove(a, 0, 0));
                assertEquals(new StructuralCommandReport(0, 0, 0, 0), commands.flush(0));
                var partial = commands.flush(2);
                assertEquals(new StructuralCommandReport(1, 1, 0, 0), partial);
                assertEquals(2, partial.processed());
                assertTrue(store.hasComponent(a, 0));
                assertEquals(3, commands.size());
                assertTrue(commands.tryAdd(a, 0, 2));
                assertTrue(commands.tryDestroy(b));
                assertFalse(commands.tryAdd(a, 0, 2));
                assertEquals(new StructuralCommandReport(3, 0, 2, 0), commands.flush(10));
                assertEquals(0, commands.size());
                assertTrue(store.hasComponent(a, 0));
                assertFalse(store.isLiveLocal(b));
                long fresh = store.tryCreateLocal(plain, 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals((int) b, (int) fresh);
                assertNotEquals(b, fresh);
                assertTrue(commands.tryDestroy(b));
                assertEquals(new StructuralCommandReport(0, 0, 1, 0), commands.flush(1));
                assertTrue(store.isLiveLocal(fresh));
                assertTrue(commands.tryDestroy(a));
                commands.clear();
                assertEquals(0, commands.size());
                assertEquals(new StructuralCommandReport(0, 0, 0, 0), commands.flush(1));
                assertTrue(store.isLiveLocal(a));
                assertEquals(1, store.countMatching(new QuerySpecification(tag, empty, empty)));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void admissionRejectionDoesNotBlockFollowingCommands() {
        var catalog = catalog();
        var empty = ArchetypeSignature.of(catalog, List.of());
        var layout = new ArchetypeLayout(empty);
        var budget = new MemoryBudget(BUDGET);
        try (var scope = new MemoryScope(budget, MemoryBackend.HEAP);
                var store = EcsStorage.open(budget, MemoryBackend.HEAP, 1024, 1, catalog)
                        .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            var arena = scope.allocateArena(COMMAND_BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var commands = store.allocateCommandBuffer(arena, 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            long a = store.tryCreateLocal(layout, 1).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertTrue(commands.tryAdd(a, 0, 1));
            assertTrue(commands.tryDestroy(a));
            assertEquals(new StructuralCommandReport(1, 0, 0, 1), commands.flush(2));
            assertEquals(0, store.size());
            assertEquals(0, commands.size());
            assertEquals(1, store.chunkCount());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void bufferChecksArenaAndStorageLifetimeIndependently() {
        var catalog = catalog();
        var budget = new MemoryBudget(BUDGET);
        var scope = new MemoryScope(budget, MemoryBackend.NATIVE);
        var store = EcsStorage.open(budget, MemoryBackend.NATIVE, 1024, 2, catalog)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        try (scope; store) {
            var arena = scope.allocateArena(COMMAND_BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var commands = store.allocateCommandBuffer(arena, 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            try (var other = new MemoryScope(budget, MemoryBackend.NATIVE)) {
                var otherArena = other.allocateArena(COMMAND_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var expired = store.allocateCommandBuffer(otherArena, 1)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                other.close();
                assertThrows(IllegalStateException.class, expired::size);
                assertThrows(IllegalStateException.class, () -> expired.tryDestroy(0));
                assertThrows(IllegalStateException.class, () -> expired.flush(0));
            }
            store.close();
            assertThrows(IllegalStateException.class, commands::size);
            assertThrows(IllegalStateException.class, () -> commands.flush(0));
            assertThrows(IllegalStateException.class, () -> commands.tryDestroy(0));
            assertThrows(IllegalStateException.class, commands::clear);
        }
        assertEquals(0, budget.reservedBytes());
    }
}
