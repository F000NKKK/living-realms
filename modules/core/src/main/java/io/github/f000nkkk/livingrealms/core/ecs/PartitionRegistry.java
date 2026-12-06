package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.ScratchError;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Bounded owner-local directory of partition identities and their attached ECS stores. */
public final class PartitionRegistry {

    private final UUID registryId;
    private final GenerationalSlots slots;
    private final TreeMap<NamespacedId, PartitionRef> byName = new TreeMap<>();
    private final Map<PartitionRef, EcsStorage> stores = new HashMap<>();
    private final Map<UUID, PartitionRef> routes = new HashMap<>();
    private final PartitionWorkDistributor distributor = new PartitionWorkDistributor();
    private final ParallelJobBudget backgroundBudget;

    private PartitionRegistry(UUID registryId, GenerationalSlots slots, ParallelJobBudget backgroundBudget) {
        this.registryId = registryId;
        this.slots = slots;
        this.backgroundBudget = backgroundBudget;
    }

    /** Slot metadata is allocated through LRMS; the caller owns the arena lifetime. */
    public static Result<PartitionRegistry, ScratchError> allocate(ArenaStorage arena, int capacity) {
        return allocate(arena, capacity, Integer.MAX_VALUE);
    }

    /** Explicit aggregate ceiling for all background trackers attached to this registry. */
    public static Result<PartitionRegistry, ScratchError> allocate(
            ArenaStorage arena, int capacity, int backgroundCapacity) {
        var budget = new ParallelJobBudget(backgroundCapacity);
        var id = UUID.randomUUID();
        return GenerationalSlots.allocate(arena, capacity)
                .map(slots -> new PartitionRegistry(id, slots, budget));
    }

    public int capacity() {
        return slots.capacity();
    }

    public int size() {
        return slots.liveCount();
    }

    public Result<PartitionRef, PartitionRegistrationError> register(NamespacedId name) {
        slots.liveCount();
        requireNonNull(name);
        if (byName.containsKey(name)) {
            return err(PartitionRegistrationError.DUPLICATE_NAME);
        }
        long handle = slots.tryAcquire();
        if (handle == GenerationalSlots.NO_HANDLE) {
            return err(PartitionRegistrationError.CAPACITY_EXHAUSTED);
        }
        var ref = new PartitionRef(registryId, handle, name);
        byName.put(name, ref);
        return ok(ref);
    }

    public Option<PartitionRef> find(NamespacedId name) {
        slots.liveCount();
        return fromNullable(byName.get(requireNonNull(name)));
    }

    public boolean isLive(PartitionRef ref) {
        slots.liveCount();
        requireNonNull(ref);
        return ref.equals(byName.get(ref.name()));
    }

    /**
     * Removes metadata only after the attached store has been closed. The caller
     * must ensure that no route or outstanding work still depends on this identity.
     */
    public boolean unregister(PartitionRef ref) {
        if (!isLive(ref)) {
            return false;
        }
        if (stores.containsKey(ref)) {
            throw new IllegalStateException("Partition still owns an ECS store");
        }
        slots.release(ref.handle());
        byName.remove(ref.name());
        return true;
    }

    /**
     * Opens exactly one reclaimable ECS store for a live identity, on the registry
     * owner thread. The total child ceiling includes the registry and chunk arenas.
     * Failed memory admission does not attach a store.
     *
     * The returned store is borrowed by trusted owner-local callers; it must
     * be closed through closeStorage, never directly or on another thread.
     */
    public Result<EcsStorage, MemoryError> openStorage(PartitionRef ref, MemoryBudget parent,
            MemoryBackend backend, int registryBytes, int entityCapacity,
            ComponentTypeRegistry catalog, long totalBytes) {
        if (!isLive(ref)) {
            throw new IllegalArgumentException("Partition identity is not live");
        }
        if (stores.containsKey(ref)) {
            throw new IllegalStateException("Partition already owns an ECS store");
        }
        return EcsStorage.openReclaimable(parent, backend, registryBytes, entityCapacity, catalog, totalBytes)
                .map(store -> {
                    stores.put(ref, store);
                    routes.put(store.registryId(), ref);
                    return store;
                });
    }

    /** Absent identities have no lifecycle state. */
    public Option<PartitionState> state(PartitionRef ref) {
        if (!isLive(ref)) {
            return none();
        }
        var store = stores.get(ref);
        if (store == null) {
            return some(PartitionState.REGISTERED);
        }
        return some(store.isDraining() ? PartitionState.DRAINING : PartitionState.ACTIVE);
    }

    /**
     * Stops entity admission and system ticks, while leaving routing and
     * outgoing migration available. Idempotent for a draining attachment.
     * Stops attached background admission and requests cancellation without waiting.
     */
    public boolean beginDrain(PartitionRef ref) {
        slots.liveCount();
        var store = stores.get(requireNonNull(ref));
        if (store == null) {
            return false;
        }
        store.beginDrain();
        return true;
    }

    /**
     * Attaches one snapshot publisher and bounded job tracker to the active store.
     * The supplied budget accounts for snapshots; the shared pool remains caller-owned.
     */
    public PartitionBackground openBackground(PartitionRef ref, MemoryBudget budget,
            MemoryBackend backend, int retirementCapacity, SystemWorkerPool workers, int jobCapacity) {
        slots.liveCount();
        var store = stores.get(requireNonNull(ref));
        if (store == null) {
            throw new IllegalArgumentException("Partition has no attached store");
        }
        return store.openBackground(budget, backend, retirementCapacity, workers, jobCapacity, backgroundBudget);
    }

    /** Aggregate admitted jobs, including queued and cancelled but unreaped work. */
    public int backgroundActiveCount() {
        slots.liveCount();
        return backgroundBudget.activeCount();
    }

    public int backgroundCapacity() {
        slots.liveCount();
        return backgroundBudget.capacity();
    }

    /** Reaps all attached trackers without waiting, including partitions not offering work. */
    public int reapBackgroundJobs() {
        slots.liveCount();
        int reaped = 0;
        for (var store : stores.values()) {
            reaped += store.reapBackgroundJobs();
        }
        return reaped;
    }

    /** Nonblocking owner-side reclamation; true means a draining store has no background work. */
    public boolean pollDrain(PartitionRef ref) {
        slots.liveCount();
        var store = stores.get(requireNonNull(ref));
        return store != null && store.pollDrain();
    }

    /**
     * Attempts at most the supplied budget of detached jobs, one per offered
     * partition, in rotating namespaced order. Unattempted offers remain with
     * the caller; no retry queue or worker wait is introduced.
     */
    public List<PartitionWorkDistributor.Dispatch> dispatchBackground(
            List<PartitionWorkDistributor.Offer> offers, int attemptBudget) {
        slots.liveCount();
        return distributor.dispatch(this, offers, attemptBudget);
    }

    Result<ParallelSnapshotJob, ParallelJobRejection> submitBackground(
            PartitionRef ref, ParallelIntTask task) {
        var store = stores.get(ref);
        if (store == null) {
            return err(ParallelJobRejection.PARTITION_UNAVAILABLE);
        }
        return store.trySubmitBackground(task);
    }

    /** Owner-local lookup. A stale or foreign identity cannot resolve a store. */
    public Option<EcsStorage> storage(PartitionRef ref) {
        slots.liveCount();
        return fromNullable(stores.get(requireNonNull(ref)));
    }

    /**
     * Closes an empty attached store and releases its complete reservation before
     * detaching it. Nonempty stores must be drained explicitly; active ECS phases
     * are rejected by the storage itself. Returns false for an absent attachment.
     */
    public boolean closeStorage(PartitionRef ref) {
        slots.liveCount();
        var store = stores.get(requireNonNull(ref));
        if (store == null) {
            return false;
        }
        if (store.size() != 0) {
            throw new IllegalStateException("Partition storage is not empty");
        }
        var registryId = store.registryId();
        store.close();
        stores.remove(ref);
        routes.remove(registryId);
        return true;
    }

    /**
     * Resolves a live registry-qualified entity reference to its current partition.
     * Routing metadata is per attached store, not per entity. A destroyed entity
     * or a closed/replaced store cannot resolve even when packed slots are reused.
     */
    public Option<PartitionRef> route(EntityRef entity) {
        slots.liveCount();
        var partition = routes.get(requireNonNull(entity).registryId());
        if (partition == null) {
            return none();
        }
        return stores.get(partition).isLive(entity) ? some(partition) : none();
    }

    /**
     * Moves a live entity into a different attached store. The old qualified
     * reference expires on success; the returned reference is the new address.
     */
    public Result<EntityRef, PartitionMigrationError> migrate(EntityRef entity,
            PartitionRef destination, int chunkCapacity) {
        slots.liveCount();
        requireNonNull(entity);
        requireNonNull(destination);
        if (chunkCapacity <= 0) {
            throw new IllegalArgumentException("Chunk capacity must be positive");
        }
        var source = routes.get(entity.registryId());
        if (source == null || !stores.get(source).isLive(entity)) {
            return err(PartitionMigrationError.SOURCE_NOT_FOUND);
        }
        var target = stores.get(destination);
        if (target == null) {
            return err(PartitionMigrationError.DESTINATION_NOT_FOUND);
        }
        if (source.equals(destination)) {
            return err(PartitionMigrationError.SAME_PARTITION);
        }
        if (target.isDraining()) {
            return err(PartitionMigrationError.DESTINATION_DRAINING);
        }
        return stores.get(source).migrateTo(entity.handle(), target, chunkCapacity, () -> {});
    }

    /** Immutable point-in-time directory in namespaced ID order. */
    public List<PartitionRef> snapshot() {
        slots.liveCount();
        return List.copyOf(byName.values());
    }
}
