package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.List;

import io.github.f000nkkk.livingrealms.core.ecs.ArchetypeLayout;
import io.github.f000nkkk.livingrealms.core.ecs.ArchetypeSignature;
import io.github.f000nkkk.livingrealms.core.ecs.ComponentField;
import io.github.f000nkkk.livingrealms.core.ecs.ComponentSchema;
import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EcsStorage;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;

/** Shared owner-local fixture for large-scale ECS benchmarks, not a production simulation. */
final class EcsBenchmarkFixture implements AutoCloseable {

    static final NamespacedId POSITION = new NamespacedId("benchmark", "position");
    static final NamespacedId TAG = new NamespacedId("benchmark", "tag");
    static final int POSITION_ORDINAL = 0;
    static final int TAG_ORDINAL = 1;
    static final int X_FIELD = 0;
    static final int Y_FIELD = 1;
    static final int CHUNK_CAPACITY = 256;
    static final int REGISTRY_BYTES_PER_ENTITY = 64;

    private final MemoryBudget memory;
    private final ComponentTypeRegistry catalog;
    private final ArchetypeLayout layout;
    private final EcsStorage store;
    private final long[] handles;
    private final long expectedChecksum;

    EcsBenchmarkFixture(MemoryBackend backend, int entities) {
        this(backend, entities, false);
    }

    EcsBenchmarkFixture(MemoryBackend backend, int entities, boolean structuralReserve) {
        catalog = createCatalog();
        layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(POSITION)));
        int registryBytes = Math.multiplyExact(entities, REGISTRY_BYTES_PER_ENTITY);
        int fullChunks = entities / CHUNK_CAPACITY;
        int remainder = entities % CHUNK_CAPACITY;
        long chunkBytes = Math.multiplyExact((long) fullChunks, layout.endOffset(0, CHUNK_CAPACITY));
        if (remainder != 0) {
            chunkBytes = Math.addExact(chunkBytes, layout.endOffset(0, remainder));
        }
        long totalBytes = Math.addExact(registryBytes, chunkBytes);
        long limit = structuralReserve ? Math.addExact(totalBytes,
                Math.multiplyExact((long) (fullChunks + (remainder == 0 ? 0 : 1)),
                        layout.endOffset(0, Math.min(entities, CHUNK_CAPACITY)))) : totalBytes;
        memory = new MemoryBudget(limit);
        handles = new long[entities];
        expectedChecksum = (long) entities * (entities - 1);
        store = EcsStorage.openReclaimable(memory, backend, registryBytes, entities, catalog, limit)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        try {
            for (int index = 0; index < entities; index++) {
                long handle = store.tryCreateLocal(layout, CHUNK_CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                if (handle == GenerationalSlots.NO_HANDLE) {
                    throw new IllegalStateException("Benchmark entity capacity exhausted");
                }
                handles[index] = handle;
                store.setInt(handle, POSITION_ORDINAL, X_FIELD, index);
                store.setInt(handle, POSITION_ORDINAL, Y_FIELD, entities - index - 1);
            }
            int expectedChunks = fullChunks + (remainder == 0 ? 0 : 1);
            if (store.size() != entities || store.chunkCount() != expectedChunks
                    || memory.reservedBytes() != totalBytes || readChecksum() != expectedChecksum) {
                throw new IllegalStateException("Benchmark fixture initialization mismatch");
            }
        } catch (RuntimeException | Error failure) {
            store.close();
            throw failure;
        }
    }

    static ComponentTypeRegistry createCatalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(POSITION, 1, List.of(
                new ComponentField(new NamespacedId("benchmark", "x"), ArenaColumnType.INT),
                new ComponentField(new NamespacedId("benchmark", "y"), ArenaColumnType.INT))));
        builder.register(new ComponentSchema(TAG, 1, List.of()));
        return builder.build(Revision.INITIAL);
    }

    EcsStorage store() {
        return store;
    }

    ComponentTypeRegistry catalog() {
        return catalog;
    }

    ArchetypeLayout layout() {
        return layout;
    }

    long[] handles() {
        return handles;
    }

    long reservedBytes() {
        return memory.reservedBytes();
    }

    long expectedChecksum() {
        return expectedChecksum;
    }

    long readChecksum() {
        long sum = 0;
        for (long handle : handles) {
            sum += store.getInt(handle, POSITION_ORDINAL, X_FIELD);
            sum += store.getInt(handle, POSITION_ORDINAL, Y_FIELD);
        }
        return sum;
    }

    @Override
    public void close() {
        store.close();
        if (memory.reservedBytes() != 0) {
            throw new IllegalStateException("Benchmark leaked LRMS reservations");
        }
    }
}
