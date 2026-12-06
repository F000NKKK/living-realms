package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.ecs.ArchetypeLayout;
import io.github.f000nkkk.livingrealms.core.ecs.ArchetypeSignature;
import io.github.f000nkkk.livingrealms.core.ecs.EcsStorage;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRef;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRegistry;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;

import static io.github.f000nkkk.livingrealms.foundation.benchmark.EcsBenchmarkFixture.*;

/** Real partition directory and equally bounded stores, owned by a JMH trial. */
final class EcsDistributedFixture implements AutoCloseable {

    private static final int DIRECTORY_BYTES_PER_PARTITION = 64;

    final MemoryBudget memory;
    final MemoryScope scope;
    final PartitionRegistry registry;
    final ArchetypeLayout layout;
    final List<PartitionRef> refs;
    final List<EcsStorage> stores;

    EcsDistributedFixture(MemoryBackend backend, int partitions, int capacity, int jobs, long extraBytes) {
        var catalog = createCatalog();
        layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(POSITION)));
        int directoryBytes = Math.multiplyExact(partitions, DIRECTORY_BYTES_PER_PARTITION);
        int registryBytes = Math.multiplyExact(capacity, REGISTRY_BYTES_PER_ENTITY);
        long limit = Math.addExact(registryBytes, Math.multiplyExact(capacity, layout.rowBytes()));
        memory = new MemoryBudget(Math.addExact(directoryBytes,
                Math.addExact(Math.multiplyExact(partitions, limit), extraBytes)));
        scope = new MemoryScope(memory, backend);
        var arena = scope.allocateArena(directoryBytes).unwrapOrElse(error -> { throw new AssertionError(error); });
        registry = PartitionRegistry.allocate(arena, partitions, jobs)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var registered = new ArrayList<PartitionRef>(partitions);
        var attached = new ArrayList<EcsStorage>(partitions);
        for (int i = 0; i < partitions; i++) {
            var ref = registry.register(new NamespacedId("benchmark", "partition_" + i))
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            registered.add(ref);
            attached.add(registry.openStorage(ref, memory, backend, registryBytes, capacity, catalog, limit)
                    .unwrapOrElse(error -> { throw new AssertionError(error); }));
        }
        refs = List.copyOf(registered);
        stores = List.copyOf(attached);
    }

    long create(int partition, int index, int population) {
        var store = stores.get(partition);
        long handle = store.tryCreateLocal(layout, CHUNK_CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        if (handle == io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots.NO_HANDLE) {
            throw new IllegalStateException("Entity capacity exhausted");
        }
        store.setInt(handle, POSITION_ORDINAL, X_FIELD, index);
        store.setInt(handle, POSITION_ORDINAL, Y_FIELD, population - index - 1);
        return handle;
    }

    /** Caller terminates its workers and destroys all live entities before closing. */
    @Override
    public void close() {
        for (var ref : registry.snapshot()) {
            if (!registry.beginDrain(ref) || !registry.pollDrain(ref)
                    || !registry.closeStorage(ref) || !registry.unregister(ref)) {
                throw new IllegalStateException("Partition cleanup failed");
            }
        }
        if (registry.backgroundActiveCount() != 0) {
            throw new IllegalStateException("Leaked background slots");
        }
        scope.close();
        if (memory.reservedBytes() != 0) {
            throw new IllegalStateException("Leaked LRMS reservations");
        }
    }
}
