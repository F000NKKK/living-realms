package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Repeated bulk migration with exact aligned chunk reservation accounting. */
final class PartitionMigrationMemoryValidationTest {

    private static final NamespacedId DATA = id("data");
    private static final NamespacedId TAG = id("tag");
    private static final int DIRECTORY_BYTES = 256;
    private static final int REGISTRY_BYTES = 4096;
    private static final int ENTITIES = 32;
    private static final int CHUNK_CAPACITY = 4;
    private static final int CHUNKS = ENTITIES / CHUNK_CAPACITY;
    private static final int ROUNDS = 4;

    private static NamespacedId id(String name) {
        return new NamespacedId("livingrealms", name);
    }

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(DATA, 1, List.of(
                new ComponentField(id("byte"), ArenaColumnType.BYTE),
                new ComponentField(id("short"), ArenaColumnType.SHORT),
                new ComponentField(id("int"), ArenaColumnType.INT),
                new ComponentField(id("long"), ArenaColumnType.LONG),
                new ComponentField(id("float"), ArenaColumnType.FLOAT),
                new ComponentField(id("double"), ArenaColumnType.DOUBLE))));
        builder.register(new ComponentSchema(TAG, 1, List.of()));
        return builder.build(Revision.INITIAL);
    }

    private static void write(EcsStorage store, long handle, int index) {
        store.setByte(handle, 0, 0, (byte) (index - 64));
        store.setShort(handle, 0, 1, (short) (index * 257));
        store.setInt(handle, 0, 2, Integer.MIN_VALUE + index);
        store.setLong(handle, 0, 3, Long.MAX_VALUE - index);
        store.setFloat(handle, 0, 4, index * -0.25f);
        store.setDouble(handle, 0, 5, index + 0.125);
    }

    private static void verify(EcsStorage store, EntityRef ref, int index) {
        long handle = ref.handle();
        assertTrue(store.isLive(ref));
        assertTrue(store.hasComponent(handle, 0));
        assertTrue(store.hasComponent(handle, 1));
        assertEquals((byte) (index - 64), store.getByte(handle, 0, 0));
        assertEquals((short) (index * 257), store.getShort(handle, 0, 1));
        assertEquals(Integer.MIN_VALUE + index, store.getInt(handle, 0, 2));
        assertEquals(Long.MAX_VALUE - index, store.getLong(handle, 0, 3));
        assertEquals(index * -0.25f, store.getFloat(handle, 0, 4));
        assertEquals(index + 0.125, store.getDouble(handle, 0, 5));
    }

    private static EcsStorage open(PartitionRegistry registry, PartitionRef ref, MemoryBudget memory,
            MemoryBackend backend, ComponentTypeRegistry catalog, long limit) {
        return registry.openStorage(ref, memory, backend, REGISTRY_BYTES, ENTITIES, catalog, limit)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void allPrimitivePayloadsSurviveRepeatedMovesAndExactReclamation() {
        for (var backend : MemoryBackend.values()) {
            var catalog = catalog();
            var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(DATA, TAG)));
            long chunkBytes = layout.endOffset(0, CHUNK_CAPACITY);
            long populated = chunkBytes * CHUNKS;
            long baseline = DIRECTORY_BYTES + 3L * REGISTRY_BYTES;
            var memory = new MemoryBudget(baseline + 2 * populated);
            try (var scope = new MemoryScope(memory, backend)) {
                var arena = scope.allocateArena(DIRECTORY_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var registry = PartitionRegistry.allocate(arena, 3)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var a = registry.register(id("a")).unwrapOrElse(error -> { throw new AssertionError(error); });
                var b = registry.register(id("b")).unwrapOrElse(error -> { throw new AssertionError(error); });
                var limited = registry.register(id("limited")).unwrapOrElse(error -> { throw new AssertionError(error); });
                var first = open(registry, a, memory, backend, catalog, REGISTRY_BYTES + populated);
                var second = open(registry, b, memory, backend, catalog, REGISTRY_BYTES + populated);
                open(registry, limited, memory, backend, catalog, REGISTRY_BYTES);
                var refs = new ArrayList<EntityRef>();
                var expired = new ArrayList<EntityRef>();
                var owner = first;
                var target = second;
                var destination = b;
                try {
                    assertEquals(baseline, memory.reservedBytes());
                    for (int index = 0; index < ENTITIES; index++) {
                        long handle = first.tryCreateLocal(layout, CHUNK_CAPACITY)
                                .unwrapOrElse(error -> { throw new AssertionError(error); });
                        write(first, handle, index);
                        refs.add(first.referenceLocal(handle).unwrapOrElse(() -> { throw new AssertionError(); }));
                    }
                    assertEquals(baseline + populated, memory.reservedBytes());
                    for (int round = 0; round < ROUNDS; round++) {
                        var old = refs.getFirst();
                        assertEquals(err(PartitionMigrationError.DESTINATION_ALLOCATION_REJECTED),
                                registry.migrate(old, limited, CHUNK_CAPACITY));
                        assertEquals(baseline + populated, memory.reservedBytes());
                        var failure = new IllegalStateException("Injected copy failure");
                        var sourceStore = owner;
                        var destinationStore = target;
                        assertSame(failure, assertThrows(IllegalStateException.class, () ->
                                sourceStore.migrateTo(old.handle(), destinationStore, CHUNK_CAPACITY,
                                        () -> { throw failure; })));
                        assertEquals(0, target.chunkCount());
                        assertEquals(baseline + populated, memory.reservedBytes());
                        verify(owner, old, 0);
                        for (int index = 0; index < ENTITIES; index++) {
                            var previous = refs.get(index);
                            var moved = registry.migrate(previous, destination, CHUNK_CAPACITY)
                                    .unwrapOrElse(error -> { throw new AssertionError(error); });
                            expired.add(previous);
                            refs.set(index, moved);
                            verify(target, moved, index);
                            assertEquals(some(destination), registry.route(moved));
                            assertTrue(registry.route(previous).isNone());
                            long allocatedChunks = (index + CHUNK_CAPACITY) / CHUNK_CAPACITY;
                            assertEquals(baseline + populated + allocatedChunks * chunkBytes, memory.reservedBytes());
                        }
                        assertEquals(0, owner.size());
                        assertEquals(ENTITIES, target.size());
                        assertEquals(CHUNKS, owner.maintainEmptyChunks(round, new ChunkReclamationPolicy(0, 0, CHUNKS)));
                        assertEquals(0, owner.chunkCount());
                        assertEquals(baseline + populated, memory.reservedBytes());
                        for (var stale : expired) {
                            assertTrue(registry.route(stale).isNone());
                        }
                        var swap = owner;
                        owner = target;
                        target = swap;
                        destination = destination.equals(a) ? b : a;
                    }
                    for (int index = 0; index < ENTITIES; index++) {
                        verify(owner, refs.get(index), index);
                    }
                } finally {
                    for (var ref : refs) {
                        registry.route(ref).match(partition -> {
                            var store = registry.storage(partition).unwrapOrElse(() -> { throw new AssertionError(); });
                            assertTrue(store.destroyLocal(ref.handle()));
                            return true;
                        }, () -> false);
                    }
                    for (var ref : registry.snapshot()) {
                        assertTrue(registry.beginDrain(ref));
                        assertTrue(registry.pollDrain(ref));
                        assertTrue(registry.closeStorage(ref));
                        assertTrue(registry.unregister(ref));
                    }
                }
                assertEquals(DIRECTORY_BYTES, memory.reservedBytes());
            }
            assertEquals(0, memory.reservedBytes());
        }
    }
}
