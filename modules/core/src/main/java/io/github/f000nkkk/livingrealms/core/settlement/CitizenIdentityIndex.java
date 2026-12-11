package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.HashMix;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnRequest;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumns;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import io.github.f000nkkk.livingrealms.foundation.memory.LongColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.ScratchError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;

/**
 * Session-owned, append-only index for the current population admission model.
 * The full UUID is compared after hashing; handles retain their generation.
 * Publish only committed admissions. The owner must close the arena with the
 * ECS session. Future permanent citizen removal requires an explicit deletion
 * protocol before it can be enabled in the session.
 */
public final class CitizenIdentityIndex {
    private static final int SLOTS = 512;
    private static final int MASK = SLOTS - 1;
    public static final int MEMORY_BYTES = SLOTS * 3 * Long.BYTES;

    private final LongColumn high;
    private final LongColumn low;
    private final LongColumn encodedHandles;
    private int size;

    private CitizenIdentityIndex(ArenaColumns columns) {
        high = columns.longs(0);
        low = columns.longs(1);
        encodedHandles = columns.longs(2);
    }

    public static Result<CitizenIdentityIndex, ScratchError> allocate(ArenaStorage arena) {
        return requireNonNull(arena).allocateBatch(List.of(
                new ArenaColumnRequest(ArenaColumnType.LONG, SLOTS),
                new ArenaColumnRequest(ArenaColumnType.LONG, SLOTS),
                new ArenaColumnRequest(ArenaColumnType.LONG, SLOTS)))
                .map(CitizenIdentityIndex::new);
    }

    public int size() {
        encodedHandles.get(0);
        return size;
    }

    public long handle(UUID citizen) {
        int slot = find(requireNonNull(citizen));
        return slot < 0 ? GenerationalSlots.NO_HANDLE : encodedHandles.get(slot) - 1;
    }

    /** Reject duplicate UUIDs, invalid handles and full admission without mutation. */
    public boolean tryPublish(UUID citizen, long handle) {
        int slot = find(requireNonNull(citizen));
        if (handle < 0 || slot >= 0 || size == CitizenPopulation.MAX_ADMISSION_ROWS) {
            return false;
        }
        int free = ~slot;
        high.set(free, citizen.getMostSignificantBits());
        low.set(free, citizen.getLeastSignificantBits());
        // Valid packed ECS handles are nonnegative; zero denotes an empty slot.
        encodedHandles.set(free, handle + 1);
        size++;
        return true;
    }

    /** Infallible under the session's prevalidated admission invariant. */
    public void publish(UUID citizen, long handle) {
        if (!tryPublish(citizen, handle)) {
            throw new IllegalStateException("Citizen identity index admission invariant violated");
        }
    }

    private int find(UUID citizen) {
        long a = citizen.getMostSignificantBits();
        long b = citizen.getLeastSignificantBits();
        int slot = HashMix.longToInt(a ^ Long.rotateLeft(b, 17)) & MASK;
        while (encodedHandles.get(slot) != 0) {
            if (high.get(slot) == a && low.get(slot) == b) {
                return slot;
            }
            slot = (slot + 1) & MASK;
        }
        return ~slot;
    }
}
