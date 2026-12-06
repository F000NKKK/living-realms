package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;
import java.util.TreeMap;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import io.github.f000nkkk.livingrealms.foundation.memory.ScratchError;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Bounded owner-local directory of partition identities; no storage or worker is owned here. */
public final class PartitionRegistry {

    private final UUID registryId;
    private final GenerationalSlots slots;
    private final TreeMap<NamespacedId, PartitionRef> byName = new TreeMap<>();

    private PartitionRegistry(UUID registryId, GenerationalSlots slots) {
        this.registryId = registryId;
        this.slots = slots;
    }

    /** Slot metadata is allocated through LRMS; the caller owns the arena lifetime. */
    public static Result<PartitionRegistry, ScratchError> allocate(ArenaStorage arena, int capacity) {
        var id = UUID.randomUUID();
        return GenerationalSlots.allocate(arena, capacity).map(slots -> new PartitionRegistry(id, slots));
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
     * Removes metadata only. The caller must ensure that no storage, route or
     * outstanding work still depends on this identity before unregistering it.
     */
    public boolean unregister(PartitionRef ref) {
        if (!isLive(ref)) {
            return false;
        }
        slots.release(ref.handle());
        byName.remove(ref.name());
        return true;
    }

    /** Immutable point-in-time directory in namespaced ID order. */
    public List<PartitionRef> snapshot() {
        slots.liveCount();
        return List.copyOf(byName.values());
    }
}
