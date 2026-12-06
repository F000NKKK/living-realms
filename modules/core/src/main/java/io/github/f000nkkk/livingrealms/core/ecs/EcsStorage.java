package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;

import io.github.f000nkkk.livingrealms.foundation.memory.ArenaStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.InvalidMemorySize;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.ScratchError;
import io.github.f000nkkk.livingrealms.foundation.memory.InvalidScratchRequest;
import io.github.f000nkkk.livingrealms.foundation.memory.ScratchCapacityExceeded;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;

/** Single-owner coordinator. Registry, locations and chunks never escape as mutable objects. */
public final class EcsStorage implements AutoCloseable {

    private final MemoryScope scope;
    private final ArenaStorage arena;
    private final EntityRegistry registry;
    private final EntityLocationIndex locations;
    private final ComponentTypeRegistry catalog;
    private final ArrayList<ArchetypeChunk> chunks = new ArrayList<>();
    private final FreeChunkIndex freeChunks = new FreeChunkIndex();
    private final ArrayList<MemoryScope> chunkScopes = new ArrayList<>();
    private MemoryBudget chunkBudget;
    private int liveChunks;

    private EcsStorage(MemoryScope scope, ArenaStorage arena, EntityRegistry registry,
            EntityLocationIndex locations, ComponentTypeRegistry catalog) {
        this.scope = scope;
        this.arena = arena;
        this.registry = registry;
        this.locations = locations;
        this.catalog = catalog;
    }

    /** The dedicated scope rolls back the full reservation on failed initialization. */
    public static Result<EcsStorage, MemoryError> open(MemoryBudget budget, MemoryBackend backend,
            int arenaBytes, int entityCapacity, ComponentTypeRegistry catalog) {
        requireNonNull(catalog);
        if (entityCapacity <= 0) {
            throw new IllegalArgumentException("Entity capacity must be positive");
        }
        return open(budget, backend, arenaBytes, entityCapacity, catalog, () -> {});
    }

    static Result<EcsStorage, MemoryError> open(MemoryBudget budget, MemoryBackend backend,
            int arenaBytes, int entityCapacity, ComponentTypeRegistry catalog, Runnable beforePublish) {
        var scope = new MemoryScope(budget, backend);
        try {
            var result = scope.allocateArena(arenaBytes).andThen(arena ->
                    EntityRegistry.allocate(arena, entityCapacity)
                            .mapErr(error -> (MemoryError) new InvalidMemorySize(arenaBytes))
                            .andThen(registry -> EntityLocationIndex.allocate(arena, registry)
                                    .mapErr(error -> (MemoryError) new InvalidMemorySize(arenaBytes))
                                    .map(locations -> {
                                        beforePublish.run();
                                        return new EcsStorage(scope, arena, registry, locations, catalog);
                                    })));
            if (result.isErr()) {
                scope.close();
            }
            return result;
        } catch (RuntimeException | Error failure) {
            scope.close();
            throw failure;
        }
    }

    /**
     * Independent chunk arenas share a bounded child budget with the registry.
     * The total limit includes registryBytes and every live chunk allocation.
     */
    public static Result<EcsStorage, MemoryError> openReclaimable(MemoryBudget budget, MemoryBackend backend,
            int registryBytes, int entityCapacity, ComponentTypeRegistry catalog, long totalBytes) {
        var bounded = budget.child(totalBytes);
        return open(bounded, backend, registryBytes, entityCapacity, catalog).map(storage -> {
            storage.chunkBudget = bounded;
            return storage;
        });
    }

    public int size() {
        return registry.size();
    }

    public int chunkCount() {
        registry.size();
        return liveChunks;
    }

    public Result<Integer, ScratchError> addChunk(ArchetypeLayout layout, int capacity) {
        return addChunk(layout, capacity, () -> {});
    }

    Result<Integer, ScratchError> addChunk(ArchetypeLayout layout, int capacity, Runnable beforePublish) {
        registry.size();
        requireNonNull(layout);
        if (layout.signature().catalog() != catalog) {
            throw new IllegalArgumentException("Foreign component catalog");
        }
        int id = chunks.size();
        chunks.ensureCapacity(Math.incrementExact(id));
        chunkScopes.ensureCapacity(Math.incrementExact(id));
        if (chunkBudget == null) {
            return ArchetypeChunk.allocate(arena, registry, layout, capacity)
                    .map(chunk -> registerChunk(id, chunk, null));
        }
        long bytes = layout.endOffset(0, capacity);
        if (bytes > Integer.MAX_VALUE) {
            return err(new InvalidScratchRequest(capacity, Long.BYTES));
        }
        var owned = new MemoryScope(chunkBudget, scope.backend());
        try {
            var result = owned.allocateArena((int) bytes)
                    .mapErr(error -> (ScratchError) new ScratchCapacityExceeded(
                            (int) bytes, Long.BYTES, (int) Math.min(Integer.MAX_VALUE, chunkBudget.availableBytes())))
                    .andThen(region -> ArchetypeChunk.allocate(region, registry, layout, capacity))
                    .map(chunk -> {
                        beforePublish.run();
                        return registerChunk(id, chunk, owned);
                    });
            if (result.isErr()) {
                owned.close();
            }
            return result;
        } catch (RuntimeException | Error failure) {
            owned.close();
            throw failure;
        }
    }

    private int registerChunk(int id, ArchetypeChunk chunk, MemoryScope owned) {
        freeChunks.register(chunk.layout().signature());
        chunks.add(chunk);
        chunkScopes.add(owned);
        liveChunks++;
        return id;
    }

    /** Explicit cold-path reclamation; nonempty, already removed and fixed-arena chunks are retained. */
    public boolean reclaimEmptyChunk(int chunkId) {
        registry.size();
        var chunk = chunks.get(chunkId);
        var owned = chunkScopes.get(chunkId);
        if (owned == null || chunk.size() != 0) {
            return false;
        }
        owned.close();
        freeChunks.markFull(chunkId);
        chunks.set(chunkId, null);
        chunkScopes.set(chunkId, null);
        liveChunks--;
        return true;
    }

    private ArchetypeChunk requireChunk(int id) {
        var chunk = chunks.get(id);
        if (chunk == null) {
            throw new IllegalArgumentException("Chunk has been reclaimed");
        }
        return chunk;
    }

    /**
     * Reuses an indexed non-full chunk with this exact signature, or allocates one.
     * NO_HANDLE indicates exhausted entity slots; typed scratch errors indicate
     * rejected chunk allocation. No chunk is allocated when slots are exhausted.
     */
    public Result<Long, ScratchError> tryCreateLocal(ArchetypeLayout layout, int chunkCapacity) {
        registry.size();
        requireNonNull(layout);
        if (layout.signature().catalog() != catalog) {
            throw new IllegalArgumentException("Foreign component catalog");
        }
        if (chunkCapacity <= 0) {
            throw new IllegalArgumentException("Chunk capacity must be positive");
        }
        int available = registry.availableCount();
        if (available == 0) {
            return ok(GenerationalSlots.NO_HANDLE);
        }
        int id = freeChunks.firstAvailable(layout.signature());
        if (id != FreeChunkIndex.ABSENT) {
            return ok(tryCreateLocal(id));
        }
        return addChunk(layout, Math.min(chunkCapacity, available)).map(this::tryCreateLocal);
    }

    public long tryCreateLocal(int chunkId) {
        registry.size();
        var chunk = requireChunk(chunkId);
        if (chunk.size() == chunk.capacity()) {
            return GenerationalSlots.NO_HANDLE;
        }
        long handle = registry.tryCreateLocal();
        if (handle == GenerationalSlots.NO_HANDLE) {
            return handle;
        }
        int row = chunk.tryAppend(handle);
        locations.tryBind(handle, EntityLocationIndex.pack(chunkId, row));
        if (chunk.size() == chunk.capacity()) {
            freeChunks.markFull(chunkId);
        }
        return handle;
    }

    public boolean isLiveLocal(long handle) {
        return registry.isLiveLocal(handle);
    }

    public long locationOf(long handle) {
        return locations.findLocal(handle);
    }

    public boolean destroyLocal(long handle) {
        long address = locations.findLocal(handle);
        if (address == EntityLocationIndex.ABSENT) {
            return false;
        }
        int chunkId = EntityLocationIndex.chunkId(address);
        int row = EntityLocationIndex.row(address);
        var chunk = chunks.get(chunkId);
        int last = chunk.size() - 1;
        long moved = chunk.removeAt(row);
        if (moved != GenerationalSlots.NO_HANDLE) {
            locations.tryMove(moved, EntityLocationIndex.pack(chunkId, last), address);
        }
        locations.tryUnbind(handle, address);
        registry.destroyLocal(handle);
        freeChunks.markAvailable(chunkId);
        return true;
    }

    private long requireLocation(long handle) {
        long address = locations.findLocal(handle);
        if (address == EntityLocationIndex.ABSENT) {
            throw new IllegalArgumentException("Entity is not placed");
        }
        return address;
    }

    public byte getByte(long handle, int component, int field) {
        long address = requireLocation(handle);
        return chunks.get(EntityLocationIndex.chunkId(address))
                .getByte(EntityLocationIndex.row(address), component, field);
    }

    public void setByte(long handle, int component, int field, byte value) {
        long address = requireLocation(handle);
        chunks.get(EntityLocationIndex.chunkId(address))
                .setByte(EntityLocationIndex.row(address), component, field, value);
    }

    public short getShort(long handle, int component, int field) {
        long address = requireLocation(handle);
        return chunks.get(EntityLocationIndex.chunkId(address))
                .getShort(EntityLocationIndex.row(address), component, field);
    }

    public void setShort(long handle, int component, int field, short value) {
        long address = requireLocation(handle);
        chunks.get(EntityLocationIndex.chunkId(address))
                .setShort(EntityLocationIndex.row(address), component, field, value);
    }

    public int getInt(long handle, int component, int field) {
        long address = requireLocation(handle);
        return chunks.get(EntityLocationIndex.chunkId(address))
                .getInt(EntityLocationIndex.row(address), component, field);
    }

    public void setInt(long handle, int component, int field, int value) {
        long address = requireLocation(handle);
        chunks.get(EntityLocationIndex.chunkId(address))
                .setInt(EntityLocationIndex.row(address), component, field, value);
    }

    public long getLong(long handle, int component, int field) {
        long address = requireLocation(handle);
        return chunks.get(EntityLocationIndex.chunkId(address))
                .getLong(EntityLocationIndex.row(address), component, field);
    }

    public void setLong(long handle, int component, int field, long value) {
        long address = requireLocation(handle);
        chunks.get(EntityLocationIndex.chunkId(address))
                .setLong(EntityLocationIndex.row(address), component, field, value);
    }

    public float getFloat(long handle, int component, int field) {
        long address = requireLocation(handle);
        return chunks.get(EntityLocationIndex.chunkId(address))
                .getFloat(EntityLocationIndex.row(address), component, field);
    }

    public void setFloat(long handle, int component, int field, float value) {
        long address = requireLocation(handle);
        chunks.get(EntityLocationIndex.chunkId(address))
                .setFloat(EntityLocationIndex.row(address), component, field, value);
    }

    public double getDouble(long handle, int component, int field) {
        long address = requireLocation(handle);
        return chunks.get(EntityLocationIndex.chunkId(address))
                .getDouble(EntityLocationIndex.row(address), component, field);
    }

    public void setDouble(long handle, int component, int field, double value) {
        long address = requireLocation(handle);
        chunks.get(EntityLocationIndex.chunkId(address))
                .setDouble(EntityLocationIndex.row(address), component, field, value);
    }

    @Override
    public void close() {
        // scope.state verifies owner before any child mutation.
        scope.state();
        for (int id = chunkScopes.size() - 1; id >= 0; id--) {
            var owned = chunkScopes.get(id);
            if (owned != null) {
                owned.close();
                chunkScopes.set(id, null);
                chunks.set(id, null);
            }
        }
        scope.close();
    }
}
