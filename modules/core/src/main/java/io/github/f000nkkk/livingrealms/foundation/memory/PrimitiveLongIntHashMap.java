package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.List;
import java.util.NoSuchElementException;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;

/** Bounded, owner-confined long-to-int map with linear probing and backward-shift deletion. */
public final class PrimitiveLongIntHashMap {

    private static final int EMPTY = 0;
    private static final int OCCUPIED = 1;
    private static final int MIN_SLOTS = 2;
    private static final int MAX_SLOTS = 1 << 27;
    private static final int LOAD_NUMERATOR = 3;
    private static final int LOAD_DENOMINATOR = 4;
    private static final int MIX_SHIFT = 33;
    private static final long MIX_FIRST = 0xff51afd7ed558ccdL;
    private static final long MIX_SECOND = 0xc4ceb9fe1a85ec53L;

    private final LongColumn keys;
    private final IntColumn values;
    private final ByteColumn states;
    private final int mask;
    private final int capacity;
    private int size;

    private PrimitiveLongIntHashMap(ArenaColumns columns) {
        keys = columns.longs(0);
        values = columns.ints(1);
        states = columns.bytes(2);
        mask = keys.length() - 1;
        capacity = (int) ((long) keys.length() * LOAD_NUMERATOR / LOAD_DENOMINATOR);
    }

    /** Slot count must be a power of two. At most 75% of slots may be occupied. */
    public static Result<PrimitiveLongIntHashMap, ScratchError> allocate(ArenaStorage arena, int slots) {
        requireNonNull(arena);
        if (slots < MIN_SLOTS || slots > MAX_SLOTS || Integer.bitCount(slots) != 1) {
            return err(new InvalidScratchRequest(slots, Long.BYTES));
        }
        return arena.allocateBatch(List.of(
                new ArenaColumnRequest(ArenaColumnType.LONG, slots),
                new ArenaColumnRequest(ArenaColumnType.INT, slots),
                new ArenaColumnRequest(ArenaColumnType.BYTE, slots)))
                .map(PrimitiveLongIntHashMap::new);
    }

    public int slotCount() {
        return keys.length();
    }

    public int capacity() {
        return capacity;
    }

    public long byteSize() {
        return keys.byteSize() + values.byteSize() + states.byteSize();
    }

    public int size() {
        states.get(0);
        return size;
    }

    public boolean containsKey(long key) {
        return find(key) >= 0;
    }

    public int get(long key) {
        int index = find(key);
        if (index < 0) {
            throw new NoSuchElementException("Key not present");
        }
        return values.get(index);
    }

    public int getOrDefault(long key, int fallback) {
        int index = find(key);
        return index < 0 ? fallback : values.get(index);
    }

    /** Updates existing keys even at capacity. New keys are rejected without mutation when full. */
    public boolean tryPut(long key, int value) {
        int index = find(key);
        if (index >= 0) {
            values.set(index, value);
            return true;
        }
        if (size == capacity) {
            return false;
        }
        int slot = ~index;
        keys.set(slot, key);
        values.set(slot, value);
        states.set(slot, (byte) OCCUPIED);
        size++;
        return true;
    }

    public boolean remove(long key) {
        int index = find(key);
        if (index < 0) {
            return false;
        }
        shiftDelete(index);
        size--;
        return true;
    }

    /** Clears occupancy, retaining all allocated columns. */
    public void clear() {
        for (int i = 0; i < slotCount(); i++) {
            states.set(i, (byte) EMPTY);
        }
        size = 0;
    }

    /** Existing slot or bitwise complement of the first free slot. */
    private int find(long key) {
        int index = home(key);
        while (states.get(index) == OCCUPIED) {
            if (keys.get(index) == key) {
                return index;
            }
            index = (index + 1) & mask;
        }
        return ~index;
    }

    private void shiftDelete(int hole) {
        int scan = (hole + 1) & mask;
        while (states.get(scan) == OCCUPIED) {
            long key = keys.get(scan);
            int home = home(key);
            // Move a key if its probe path crosses the hole, including wraparound.
            if (((hole - home) & mask) < ((scan - home) & mask)) {
                keys.set(hole, key);
                values.set(hole, values.get(scan));
                hole = scan;
            }
            scan = (scan + 1) & mask;
        }
        states.set(hole, (byte) EMPTY);
    }

    private int home(long key) {
        long mixed = key;
        mixed ^= mixed >>> MIX_SHIFT;
        mixed *= MIX_FIRST;
        mixed ^= mixed >>> MIX_SHIFT;
        mixed *= MIX_SECOND;
        mixed ^= mixed >>> MIX_SHIFT;
        return (int) mixed & mask;
    }
}
