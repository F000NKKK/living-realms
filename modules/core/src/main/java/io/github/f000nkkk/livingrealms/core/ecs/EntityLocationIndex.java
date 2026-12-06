package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnRequest;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumns;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.IntColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.LongColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.ScratchError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;

/** Owner-confined direct slot-to-location index. Structural writes are package-local. */
public final class EntityLocationIndex {

    public static final long ABSENT = 0L;

    private final EntityRegistry registry;
    private final IntColumn generations;
    private final LongColumn addresses;

    private EntityLocationIndex(EntityRegistry registry, ArenaColumns columns) {
        this.registry = registry;
        generations = columns.ints(0);
        addresses = columns.longs(1);
    }

    /** All per-slot index storage is admitted atomically through LRMS. */
    public static Result<EntityLocationIndex, ScratchError> allocate(ArenaStorage arena, EntityRegistry registry) {
        requireNonNull(arena);
        requireNonNull(registry).size();
        int capacity = registry.capacity();
        return arena.allocateBatch(List.of(
                new ArenaColumnRequest(ArenaColumnType.INT, capacity),
                new ArenaColumnRequest(ArenaColumnType.LONG, capacity)))
                .map(columns -> new EntityLocationIndex(registry, columns));
    }

    public int capacity() {
        return addresses.length();
    }

    public long byteSize() {
        return generations.byteSize() + addresses.byteSize();
    }

    /** Zero is reserved for absence; chunk IDs and rows are nonnegative signed integers. */
    public static long pack(int chunkId, int row) {
        if (chunkId < 0 || row < 0) {
            throw new IllegalArgumentException("Negative chunk ID or row");
        }
        return ((Integer.toUnsignedLong(chunkId) + 1) << Integer.SIZE) | Integer.toUnsignedLong(row);
    }

    public static int chunkId(long address) {
        checkAddress(address);
        return (int) ((address >>> Integer.SIZE) - 1);
    }

    public static int row(long address) {
        checkAddress(address);
        return (int) address;
    }

    private static void checkAddress(long address) {
        long high = address >>> Integer.SIZE;
        if (high == 0 || high > (long) Integer.MAX_VALUE + 1 || (int) address < 0) {
            throw new IllegalArgumentException("Invalid entity location");
        }
    }

    public long findLocal(long handle) {
        // Check the arena even when the handle is invalid or the registry is foreign.
        addresses.get(0);
        if (!registry.isLiveLocal(handle)) {
            return ABSENT;
        }
        int index = (int) handle;
        if (generations.get(index) != (int) (handle >>> Integer.SIZE)) {
            return ABSENT;
        }
        return addresses.get(index);
    }

    public long find(EntityRef ref) {
        addresses.get(0);
        return registry.isLive(requireNonNull(ref)) ? findLocal(ref.handle()) : ABSENT;
    }

    /** Rejects a duplicate binding, including a different requested location. */
    boolean tryBind(long handle, long address) {
        checkAddress(address);
        if (findLocal(handle) != ABSENT || !registry.isLiveLocal(handle)) {
            return false;
        }
        int index = (int) handle;
        generations.set(index, (int) (handle >>> Integer.SIZE));
        addresses.set(index, address);
        return true;
    }

    /** Compare-and-replace protects against stale structural commands. */
    boolean tryMove(long handle, long expected, long destination) {
        checkAddress(expected);
        checkAddress(destination);
        if (findLocal(handle) != expected) {
            return false;
        }
        addresses.set((int) handle, destination);
        return true;
    }

    /** Must precede registry destruction in the storage coordinator. */
    boolean tryUnbind(long handle, long expected) {
        checkAddress(expected);
        if (findLocal(handle) != expected) {
            return false;
        }
        addresses.set((int) handle, ABSENT);
        return true;
    }
}
