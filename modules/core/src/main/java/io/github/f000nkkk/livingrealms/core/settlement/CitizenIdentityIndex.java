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
import io.github.f000nkkk.livingrealms.foundation.memory.InvalidScratchRequest;
import io.github.f000nkkk.livingrealms.foundation.memory.ScratchError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;

/**
 * Owner-local UUID directory for one ECS registry. The full UUID is compared
 * after hashing; handles retain their generation. No row addresses are cached.
 * The caller coordinates ECS admission, deletion and replacement; this index
 * does not mutate ECS or own the arena. Never share local handles across registries.
 */
public final class CitizenIdentityIndex {
    private static final int DEFAULT_SLOTS = 512;
    private static final int MAX_SLOTS = 1 << 26;
    public static final int MEMORY_BYTES = DEFAULT_SLOTS * 3 * Long.BYTES;

    private final LongColumn high;
    private final LongColumn low;
    private final LongColumn encodedHandles;
    private final int mask;
    private final int capacity;
    private int size;

    private CitizenIdentityIndex(ArenaColumns columns) {
        this(columns, 0);
    }

    /** Package-local composition with a preflighted atomic arena batch. */
    CitizenIdentityIndex(ArenaColumns columns, int offset) {
        high = columns.longs(offset);
        low = columns.longs(offset + 1);
        encodedHandles = columns.longs(offset + 2);
        mask = high.length() - 1;
        capacity = high.length() / 2;
    }

    public static Result<CitizenIdentityIndex, ScratchError> allocate(ArenaStorage arena) {
        return allocate(arena, DEFAULT_SLOTS);
    }

    /** Power-of-two slot count, with at most half occupied. */
    public static int memoryBytes(int slots) {
        checkSlots(slots);
        return slots * 3 * Long.BYTES;
    }

    private static void checkSlots(int slots) {
        if (slots < 2 || slots > MAX_SLOTS || Integer.bitCount(slots) != 1) {
            throw new IllegalArgumentException("Invalid citizen identity index slot count");
        }
    }

    public static Result<CitizenIdentityIndex, ScratchError> allocate(ArenaStorage arena, int slots) {
        checkSlots(slots);
        return requireNonNull(arena).allocateBatch(List.of(
                new ArenaColumnRequest(ArenaColumnType.LONG, slots),
                new ArenaColumnRequest(ArenaColumnType.LONG, slots),
                new ArenaColumnRequest(ArenaColumnType.LONG, slots)))
                .map(CitizenIdentityIndex::new);
    }

    public int capacity() {
        return capacity;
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
        if (handle < 0 || slot >= 0 || size == capacity) {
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

    /** Remove only the exact published generation; stale requests cannot erase a newer binding. */
    public boolean remove(UUID citizen, long expectedHandle) {
        int slot = find(requireNonNull(citizen));
        if (slot < 0 || encodedHandles.get(slot) - 1 != expectedHandle) {
            return false;
        }
        shiftDelete(slot);
        size--;
        return true;
    }

    /** Replace a binding in the same registry after the caller validates both handles. */
    public boolean replace(UUID citizen, long expectedHandle, long replacementHandle) {
        int slot = find(requireNonNull(citizen));
        if (replacementHandle < 0 || slot < 0 || encodedHandles.get(slot) - 1 != expectedHandle) {
            return false;
        }
        encodedHandles.set(slot, replacementHandle + 1);
        return true;
    }

    /**
     * Cold rehash into a caller-owned arena. Refusal leaves this index unchanged.
     * The caller may publish the returned index only after successful copying;
     * both allocations remain charged until the old owning scope is closed.
     */
    public Result<CitizenIdentityIndex, ScratchError> copyTo(ArenaStorage arena, int slots) {
        requireNonNull(arena);
        checkSlots(slots);
        if (size() > slots / 2) {
            return err(new InvalidScratchRequest(slots, Long.BYTES));
        }
        return allocate(arena, slots).map(target -> {
            for (int i = 0; i <= mask; i++) {
                long encoded = encodedHandles.get(i);
                if (encoded != 0) {
                    target.publish(new UUID(high.get(i), low.get(i)), encoded - 1);
                }
            }
            return target;
        });
    }

    private void shiftDelete(int hole) {
        int scan = (hole + 1) & mask;
        while (encodedHandles.get(scan) != 0) {
            long a = high.get(scan);
            long b = low.get(scan);
            int home = home(a, b);
            if (((hole - home) & mask) < ((scan - home) & mask)) {
                high.set(hole, a);
                low.set(hole, b);
                encodedHandles.set(hole, encodedHandles.get(scan));
                hole = scan;
            }
            scan = (scan + 1) & mask;
        }
        encodedHandles.set(hole, 0);
    }

    private int home(long high, long low) {
        return HashMix.longToInt(high ^ Long.rotateLeft(low, 17)) & mask;
    }

    private int find(UUID citizen) {
        long a = citizen.getMostSignificantBits();
        long b = citizen.getLeastSignificantBits();
        int slot = home(a, b);
        while (encodedHandles.get(slot) != 0) {
            if (high.get(slot) == a && low.get(slot) == b) {
                return slot;
            }
            slot = (slot + 1) & mask;
        }
        return ~slot;
    }
}
