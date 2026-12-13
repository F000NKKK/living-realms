package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import io.github.f000nkkk.livingrealms.foundation.memory.ArenaStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.FloatKernels;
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
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Single-owner coordinator. Registry, locations and chunks never escape as mutable objects. */
public final class EcsStorage implements AutoCloseable {

    private final MemoryScope scope;
    private final ArenaStorage arena;
    private final EntityRegistry registry;
    private final EntityLocationIndex locations;
    private final ComponentTypeRegistry catalog;
    private final ChunkDirectory<OwnedChunk> chunks;
    private final FreeChunkIndex freeChunks = new FreeChunkIndex();
    private final ArchetypeTransitionCache transitions = new ArchetypeTransitionCache();
    private MemoryBudget chunkBudget;
    private final EmptyChunkTracker emptyChunks = new EmptyChunkTracker();
    private long maintenanceTick;
    private boolean traversing;
    private boolean executingSystems;
    private boolean draining;
    private PartitionBackground background;
    private SystemAccess activeAccess;
    private record OwnedChunk(ArchetypeChunk chunk, MemoryScope scope) {}


    private EcsStorage(MemoryScope scope, ArenaStorage arena, EntityRegistry registry,
            EntityLocationIndex locations, ComponentTypeRegistry catalog) {
        this.scope = scope;
        this.arena = arena;
        this.registry = registry;
        this.locations = locations;
        this.catalog = catalog;
        chunks = new ChunkDirectory<>(registry.capacity());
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

    /**
     * Binds a deferred command buffer to this storage. Its caller-owned arena
     * must remain open for the buffer lifetime and belongs to the same owner.
     */
    public Result<StructuralCommandBuffer, ScratchError> allocateCommandBuffer(ArenaStorage commandArena, int capacity) {
        registry.size();
        return StructuralCommandBuffer.allocate(this, commandArena, capacity);
    }

    void validateCommandComponent(int component) {
        catalog.at(component);
    }

    void checkCommandFlush() {
        checkStructuralMutation();
        registry.size();
    }

    void beginDrain() {
        checkCommandFlush();
        draining = true;
        if (background != null) {
            background.stop();
        }
    }

    PartitionBackground openBackground(MemoryBudget budget, MemoryBackend backend,
            int retirementCapacity, SystemWorkerPool workers, int jobCapacity, ParallelJobBudget jobBudget) {
        checkCommandFlush();
        checkAdmission();
        if (background != null) {
            throw new IllegalStateException("Partition already owns background work");
        }
        background = new PartitionBackground(budget, backend, retirementCapacity, workers, jobCapacity, jobBudget);
        return background;
    }

    /**
     * Binds expected detached tasks to live entities in this store and its
     * attached publisher. The caller captures the matching snapshot and keys.
     */
    public EntityResultBatch prepareEntityResultBatch(Revision revision, long tick,
            Map<ParallelTaskKey, EntityRef> targets) {
        checkCommandFlush();
        checkAdmission();
        if (background == null) {
            throw new IllegalStateException("Partition has no background work");
        }
        return new EntityResultBatch(this, background.publisher(), revision, tick, targets);
    }

    Result<ParallelSnapshotJob, ParallelJobRejection> trySubmitBackground(ParallelIntTask task) {
        registry.size();
        if (background == null) {
            return err(ParallelJobRejection.PARTITION_UNAVAILABLE);
        }
        return background.jobs().trySubmit(task);
    }

    int reapBackgroundJobs() {
        registry.size();
        return background == null ? 0 : background.jobs().reapQuiescent();
    }

    boolean pollDrain() {
        checkCommandFlush();
        return draining && (background == null || background.pollDrained());
    }

    boolean isDraining() {
        registry.size();
        return draining;
    }

    private void checkAdmission() {
        if (draining) {
            throw new IllegalStateException("Partition storage is draining");
        }
    }

    /** Caller-owned reusable plan; the storage does not retain registered queries. */
    public PreparedQuery prepareQuery(QuerySpecification query) {
        return prepareQuery(query, FloatKernels.scalar());
    }

    /** Binds an explicitly selected trusted provider for this query's lifetime. */
    public PreparedQuery prepareQuery(QuerySpecification query, FloatKernels kernels) {
        checkQuery(query);
        return new PreparedQuery(this, query, requireNonNull(kernels));
    }

    private void checkQuery(QuerySpecification query) {
        registry.size();
        requireNonNull(query);
        if (query.catalog() != catalog) {
            throw new IllegalArgumentException("Foreign component catalog");
        }
    }

    long queryRevision() {
        registry.size();
        return chunks.revision();
    }

    int[] matchingChunkIds(QuerySpecification query) {
        checkQuery(query);
        return chunks.matchingIds(entry -> query.matches(entry.chunk().layout().signature()));
    }

    void validateSystemCatalog(ComponentTypeRegistry expected) {
        registry.size();
        if (catalog != expected) {
            throw new IllegalArgumentException("Foreign system component catalog");
        }
    }

    void beginSystemExecution() {
        checkStructuralMutation();
        registry.size();
        checkAdmission();
        executingSystems = true;
    }

    void selectSystemAccess(SystemAccess access) {
        activeAccess = access;
    }

    void endSystemExecution() {
        activeAccess = null;
        executingSystems = false;
    }

    private void checkStructuralMutation() {
        scope.state();
        if (traversing || executingSystems) {
            throw new IllegalStateException("Structural mutation or execution during an active ECS phase");
        }
    }

    void visitMatchingChunks(int[] ids, FloatKernels kernels, Consumer<QueryChunk> visitor) {
        registry.size();
        requireNonNull(visitor);
        if (traversing) {
            throw new IllegalStateException("Nested query traversal");
        }
        traversing = true;
        try {
            for (int id : ids) {
                var chunk = requireChunk(id);
                if (chunk.size() == 0) {
                    continue;
                }
                var view = new QueryChunk(chunk, activeAccess, kernels);
                try {
                    visitor.accept(view);
                } finally {
                    view.invalidate();
                }
            }
        } finally {
            traversing = false;
        }
    }

    int countMatchingChunks(int[] ids) {
        int count = 0;
        for (int id : ids) {
            count += requireChunk(id).size();
        }
        return count;
    }

    int copyMatchingChunkHandles(int[] ids, long[] destination, int offset) {
        int count = countMatchingChunks(ids);
        java.util.Objects.checkFromIndexSize(offset, count, requireNonNull(destination).length);
        int cursor = offset;
        for (int id : ids) {
            cursor = copyChunkHandles(requireChunk(id), destination, cursor);
        }
        return count;
    }

    private static int copyChunkHandles(ArchetypeChunk chunk, long[] destination, int offset) {
        int rows = chunk.size();
        for (int row = 0; row < rows; row++) {
            destination[offset++] = chunk.handleAt(row);
        }
        return offset;
    }

    /** Counts matching live rows without inspecting individual entity handles. */
    public int countMatching(QuerySpecification query) {
        checkQuery(query);
        int count = 0;
        for (var entry : chunks.values()) {
            var chunk = entry.chunk();
            if (query.matches(chunk.layout().signature())) {
                count += chunk.size();
            }
        }
        return count;
    }

    /**
     * Copies matching live handles into caller-owned storage in unspecified order.
     * An insufficient destination range is rejected before any writes.
     * Handles are a point-in-time selection, not a lifetime guarantee.
     */
    public int copyMatchingHandles(QuerySpecification query, long[] destination, int offset) {
        int count = countMatching(query);
        java.util.Objects.checkFromIndexSize(offset, count, requireNonNull(destination).length);
        int cursor = offset;
        for (var entry : chunks.values()) {
            var chunk = entry.chunk();
            if (query.matches(chunk.layout().signature())) {
                cursor = copyChunkHandles(chunk, destination, cursor);
            }
        }
        return count;
    }

    public int chunkCount() {
        registry.size();
        return chunks.size();
    }

    public Result<Integer, ScratchError> addChunk(ArchetypeLayout layout, int capacity) {
        return addChunk(layout, capacity, () -> {});
    }

    Result<Integer, ScratchError> addChunk(ArchetypeLayout layout, int capacity, Runnable beforePublish) {
        checkStructuralMutation();
        registry.size();
        requireNonNull(layout);
        if (layout.signature().catalog() != catalog) {
            throw new IllegalArgumentException("Foreign component catalog");
        }
        if (!chunks.canAdd()) {
            return err(new ScratchCapacityExceeded(capacity, Long.BYTES, 0));
        }
        int id = chunks.nextId();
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
        chunks.add(new OwnedChunk(chunk, owned));
        if (owned != null) {
            emptyChunks.add(id, chunk.layout().signature(), maintenanceTick);
        }
        return id;
    }

    /** Explicit cold-path reclamation; nonempty, already removed and fixed-arena chunks are retained. */
    public boolean reclaimEmptyChunk(int chunkId) {
        checkStructuralMutation();
        registry.size();
        var entry = chunks.find(chunkId);
        if (entry == null || entry.scope() == null || entry.chunk().size() != 0) {
            return false;
        }
        entry.scope().close();
        freeChunks.remove(chunkId);
        emptyChunks.remove(chunkId);
        chunks.remove(chunkId);
        return true;
    }

    /**
     * Owner-driven maintenance. The supplied tick must be monotonic and also
     * defines the timestamp of subsequent occupancy transitions.
     */
    public int maintainEmptyChunks(long tick, ChunkReclamationPolicy policy) {
        checkStructuralMutation();
        registry.size();
        requireNonNull(policy);
        if (tick < maintenanceTick) {
            throw new IllegalArgumentException("Maintenance tick moved backwards");
        }
        maintenanceTick = tick;
        int inspections = Math.min(policy.maxInspections(), emptyChunks.size());
        int reclaimed = 0;
        for (int i = 0; i < inspections; i++) {
            var candidate = emptyChunks.rotateFirst();
            if (tick - candidate.sinceTick() >= policy.idleTicks()
                    && emptyChunks.count(candidate.signature()) > policy.reservePerArchetype()) {
                reclaimEmptyChunk(candidate.id());
                reclaimed++;
            }
        }
        return reclaimed;
    }

    private ArchetypeChunk requireChunk(int id) {
        return chunks.require(id).chunk();
    }

    /**
     * Reuses an indexed non-full chunk with this exact signature, or allocates one.
     * NO_HANDLE indicates exhausted entity slots; typed scratch errors indicate
     * rejected chunk allocation. No chunk is allocated when slots are exhausted.
     */
    public Result<Long, ScratchError> tryCreateLocal(ArchetypeLayout layout, int chunkCapacity) {
        checkStructuralMutation();
        registry.size();
        checkAdmission();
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
        checkStructuralMutation();
        registry.size();
        checkAdmission();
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
        onAppend(chunkId, chunk, row);
        return handle;
    }

    private void onAppend(int chunkId, ArchetypeChunk chunk, int row) {
        if (row == 0) {
            emptyChunks.remove(chunkId);
        }
        if (chunk.size() == chunk.capacity()) {
            freeChunks.markFull(chunkId);
        }
    }

    /**
     * Relocates an existing entity into an existing chunk. The registry slot is retained.
     * Expected capacity and stale-handle rejections leave both chunks unchanged.
     */
    public RelocationStatus relocateLocal(long handle, int targetChunkId) {
        return relocateLocal(handle, targetChunkId, () -> {});
    }

    /** Test seam runs after copying and before publication; must not reenter storage. */
    RelocationStatus relocateLocal(long handle, int targetChunkId, Runnable beforeCommit) {
        checkStructuralMutation();
        long address = locations.findLocal(handle);
        if (address == EntityLocationIndex.ABSENT) {
            return RelocationStatus.ENTITY_NOT_FOUND;
        }
        int sourceChunkId = EntityLocationIndex.chunkId(address);
        if (sourceChunkId == targetChunkId) {
            return RelocationStatus.UNCHANGED;
        }
        var target = requireChunk(targetChunkId);
        if (target.size() == target.capacity()) {
            return RelocationStatus.TARGET_FULL;
        }
        var source = requireChunk(sourceChunkId);
        int sourceRow = EntityLocationIndex.row(address);
        var plan = transitions.plan(source.layout(), target.layout());
        int targetRow = target.tryAppend(handle);
        try {
            source.transferRetainedTo(sourceRow, target, targetRow, plan);
            beforeCommit.run();
        } catch (RuntimeException | Error failure) {
            // The reservation is the last row, and occupancy indices have not been published.
            rollbackCleanup(failure, () -> target.removeAt(targetRow));
            throw failure;
        }
        // Commit boundary: owner-confined mutation, with no callbacks beyond this point.
        locations.tryMove(handle, address, EntityLocationIndex.pack(targetChunkId, targetRow));
        removePlacedRow(sourceChunkId, source, sourceRow, address);
        onAppend(targetChunkId, target, targetRow);
        return RelocationStatus.MOVED;
    }

    /** Component ordinals are local to the immutable catalog of this storage. */
    public boolean hasComponent(long handle, int component) {
        catalog.at(component);
        long address = locations.findLocal(handle);
        return address != EntityLocationIndex.ABSENT
                && requireChunk(EntityLocationIndex.chunkId(address)).layout().signature().contains(component);
    }

    public Result<RelocationStatus, ScratchError> addComponent(long handle, int component, int chunkCapacity) {
        return changeComponent(handle, component, chunkCapacity, true, () -> {});
    }

    /** Admit all required components in a single structural relocation.
     * Allocation refusal leaves the original signature and retained fields intact. */
    public Result<RelocationStatus, ScratchError> ensureComponents(long handle, int chunkCapacity, int... components) {
        checkStructuralMutation();
        registry.size();
        if (chunkCapacity <= 0) throw new IllegalArgumentException("Chunk capacity must be positive");
        for (int component : components) catalog.at(component);
        long address = locations.findLocal(handle);
        if (address == EntityLocationIndex.ABSENT) return ok(RelocationStatus.ENTITY_NOT_FOUND);
        var signature = requireChunk(EntityLocationIndex.chunkId(address)).layout().signature();
        var ids = new java.util.ArrayList<io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId>();
        for (int i = 0; i < signature.size(); i++) ids.add(catalog.at(signature.ordinalAt(i)).schema().id());
        for (int component : components) {
            if (!signature.contains(component)) ids.add(catalog.at(component).schema().id());
        }
        var required = ArchetypeSignature.of(catalog, ids);
        if (required.equals(signature)) return ok(RelocationStatus.UNCHANGED);
        int targetId = freeChunks.firstAvailable(required);
        if (targetId != FreeChunkIndex.ABSENT) return ok(relocateLocal(handle, targetId));
        return addChunk(new ArchetypeLayout(required), Math.min(chunkCapacity, registry.capacity()))
                .map(id -> relocateNewChunk(handle, id, () -> {}));
    }

    public Result<RelocationStatus, ScratchError> removeComponent(long handle, int component, int chunkCapacity) {
        return changeComponent(handle, component, chunkCapacity, false, () -> {});
    }

    Result<RelocationStatus, ScratchError> changeComponent(
            long handle, int component, int chunkCapacity, boolean add, Runnable beforeCommit) {
        checkStructuralMutation();
        registry.size();
        catalog.at(component);
        if (chunkCapacity <= 0) {
            throw new IllegalArgumentException("Chunk capacity must be positive");
        }
        long address = locations.findLocal(handle);
        if (address == EntityLocationIndex.ABSENT) {
            return ok(RelocationStatus.ENTITY_NOT_FOUND);
        }
        var signature = requireChunk(EntityLocationIndex.chunkId(address)).layout().signature();
        if (signature.contains(component) == add) {
            return ok(RelocationStatus.UNCHANGED);
        }
        var target = transitions.toggledLayout(signature, component);
        int targetId = freeChunks.firstAvailable(target.signature());
        if (targetId != FreeChunkIndex.ABSENT) {
            return ok(relocateLocal(handle, targetId, beforeCommit));
        }
        // Migration does not consume a registry slot, even when the registry is full.
        return addChunk(target, Math.min(chunkCapacity, registry.capacity()))
                .map(id -> relocateNewChunk(handle, id, beforeCommit));
    }

    private RelocationStatus relocateNewChunk(long handle, int id, Runnable beforeCommit) {
        try {
            return relocateLocal(handle, id, beforeCommit);
        } catch (RuntimeException | Error failure) {
            // Independently owned empty chunks release their reservation; fixed arenas retain
            // the empty chunk for reuse. Never reclaim a destination with committed entities.
            rollbackCleanup(failure, () -> reclaimEmptyChunk(id));
            throw failure;
        }
    }

    static void rollbackCleanup(Throwable failure, Runnable cleanup) {
        try {
            cleanup.run();
        } catch (RuntimeException | Error cleanupFailure) {
            failure.addSuppressed(cleanupFailure);
        }
    }

    /**
     * Owner-local exact-signature migration. Caller validates the qualified source
     * and distinct target; the hook is a test seam and must not reenter either store.
     */
    Result<EntityRef, PartitionMigrationError> migrateTo(long handle, EcsStorage target,
            int chunkCapacity, Runnable beforeCommit) {
        checkCommandFlush();
        target.checkCommandFlush();
        if (catalog != target.catalog) {
            return err(PartitionMigrationError.INCOMPATIBLE_CATALOG);
        }
        long address = requireLocation(handle);
        var source = requireChunk(EntityLocationIndex.chunkId(address));
        var layout = source.layout();
        var plan = transitions.plan(layout, layout);
        int existing = target.freeChunks.firstAvailable(layout.signature());
        return target.tryCreateLocal(layout, chunkCapacity).match(newHandle -> {
            if (newHandle == GenerationalSlots.NO_HANDLE) {
                return err(PartitionMigrationError.DESTINATION_FULL);
            }
            long placed = target.requireLocation(newHandle);
            int chunkId = EntityLocationIndex.chunkId(placed);
            var result = new EntityRef(target.registryId(), newHandle);
            try {
                source.copyPayloadTo(EntityLocationIndex.row(address), target.requireChunk(chunkId),
                        EntityLocationIndex.row(placed), plan);
                beforeCommit.run();
            } catch (RuntimeException | Error failure) {
                rollbackCleanup(failure, () -> target.destroyLocal(newHandle));
                if (existing == FreeChunkIndex.ABSENT) {
                    rollbackCleanup(failure, () -> target.reclaimEmptyChunk(chunkId));
                }
                throw failure;
            }
            destroyLocal(handle);
            return ok(result);
        }, error -> err(PartitionMigrationError.DESTINATION_ALLOCATION_REJECTED));
    }

    UUID registryId() {
        registry.size();
        return registry.registryId();
    }

    /** Cold boundary: qualifies a currently live local handle for cross-store routing. */
    public Option<EntityRef> referenceLocal(long handle) {
        return registry.isLiveLocal(handle) ? some(new EntityRef(registry.registryId(), handle)) : none();
    }

    public boolean isLive(EntityRef ref) {
        return registry.isLive(ref);
    }

    public boolean isLiveLocal(long handle) {
        return registry.isLiveLocal(handle);
    }

    public long locationOf(long handle) {
        return locations.findLocal(handle);
    }

    public boolean destroyLocal(long handle) {
        checkStructuralMutation();
        long address = locations.findLocal(handle);
        if (address == EntityLocationIndex.ABSENT) {
            return false;
        }
        int chunkId = EntityLocationIndex.chunkId(address);
        int row = EntityLocationIndex.row(address);
        var chunk = requireChunk(chunkId);
        removePlacedRow(chunkId, chunk, row, address);
        locations.tryUnbind(handle, address);
        registry.destroyLocal(handle);
        return true;
    }

    private void removePlacedRow(int chunkId, ArchetypeChunk chunk, int row, long address) {
        int last = chunk.size() - 1;
        long moved = chunk.removeAt(row);
        if (moved != GenerationalSlots.NO_HANDLE) {
            locations.tryMove(moved, EntityLocationIndex.pack(chunkId, last), address);
        }
        freeChunks.markAvailable(chunkId);
        if (chunkBudget != null && chunk.size() == 0) {
            emptyChunks.add(chunkId, chunk.layout().signature(), maintenanceTick);
        }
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
        SystemAccess.requireRead(activeAccess, component);
        return requireChunk(EntityLocationIndex.chunkId(address))
                .getByte(EntityLocationIndex.row(address), component, field);
    }

    public void setByte(long handle, int component, int field, byte value) {
        long address = requireLocation(handle);
        SystemAccess.requireWrite(activeAccess, component);
        requireChunk(EntityLocationIndex.chunkId(address))
                .setByte(EntityLocationIndex.row(address), component, field, value);
    }

    public short getShort(long handle, int component, int field) {
        long address = requireLocation(handle);
        SystemAccess.requireRead(activeAccess, component);
        return requireChunk(EntityLocationIndex.chunkId(address))
                .getShort(EntityLocationIndex.row(address), component, field);
    }

    public void setShort(long handle, int component, int field, short value) {
        long address = requireLocation(handle);
        SystemAccess.requireWrite(activeAccess, component);
        requireChunk(EntityLocationIndex.chunkId(address))
                .setShort(EntityLocationIndex.row(address), component, field, value);
    }

    public int getInt(long handle, int component, int field) {
        long address = requireLocation(handle);
        SystemAccess.requireRead(activeAccess, component);
        return requireChunk(EntityLocationIndex.chunkId(address))
                .getInt(EntityLocationIndex.row(address), component, field);
    }

    public void setInt(long handle, int component, int field, int value) {
        long address = requireLocation(handle);
        SystemAccess.requireWrite(activeAccess, component);
        requireChunk(EntityLocationIndex.chunkId(address))
                .setInt(EntityLocationIndex.row(address), component, field, value);
    }

    public long getLong(long handle, int component, int field) {
        long address = requireLocation(handle);
        SystemAccess.requireRead(activeAccess, component);
        return requireChunk(EntityLocationIndex.chunkId(address))
                .getLong(EntityLocationIndex.row(address), component, field);
    }

    public void setLong(long handle, int component, int field, long value) {
        long address = requireLocation(handle);
        SystemAccess.requireWrite(activeAccess, component);
        requireChunk(EntityLocationIndex.chunkId(address))
                .setLong(EntityLocationIndex.row(address), component, field, value);
    }

    public float getFloat(long handle, int component, int field) {
        long address = requireLocation(handle);
        SystemAccess.requireRead(activeAccess, component);
        return requireChunk(EntityLocationIndex.chunkId(address))
                .getFloat(EntityLocationIndex.row(address), component, field);
    }

    public void setFloat(long handle, int component, int field, float value) {
        long address = requireLocation(handle);
        SystemAccess.requireWrite(activeAccess, component);
        requireChunk(EntityLocationIndex.chunkId(address))
                .setFloat(EntityLocationIndex.row(address), component, field, value);
    }

    public double getDouble(long handle, int component, int field) {
        long address = requireLocation(handle);
        SystemAccess.requireRead(activeAccess, component);
        return requireChunk(EntityLocationIndex.chunkId(address))
                .getDouble(EntityLocationIndex.row(address), component, field);
    }

    public void setDouble(long handle, int component, int field, double value) {
        long address = requireLocation(handle);
        SystemAccess.requireWrite(activeAccess, component);
        requireChunk(EntityLocationIndex.chunkId(address))
                .setDouble(EntityLocationIndex.row(address), component, field, value);
    }

    @Override
    public void close() {
        checkStructuralMutation();
        // scope.state verifies owner before any child mutation.
        scope.state();
        if (background != null && (!draining || !background.isDrained())) {
            throw new IllegalStateException("Partition background work is not drained");
        }
        for (var entry : chunks.values()) {
            if (entry.scope() != null) {
                entry.scope().close();
            }
        }
        chunks.clear();
        freeChunks.clear();
        emptyChunks.clear();
        scope.close();
    }
}
