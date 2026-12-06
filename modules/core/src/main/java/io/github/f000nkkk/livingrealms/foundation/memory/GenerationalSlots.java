package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.EntityHandle;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;

/** Confined slot allocator. Packed handles are local to this allocator's lifetime. */
public final class GenerationalSlots {

    public static final long NO_HANDLE = -1L;
    private static final int NO_SLOT = -1;
    private static final int FREE = 0;
    private static final int LIVE = 1;
    private static final int RETIRED = 2;

    private final IntColumn generations;
    private final IntColumn nextFree;
    private final ByteColumn states;
    private final int generationLimit;
    private int freeHead;
    private int liveCount;
    private int retiredCount;

    GenerationalSlots(ArenaColumns columns, int generationLimit) {
        generations = columns.ints(0);
        nextFree = columns.ints(1);
        states = columns.bytes(2);
        this.generationLimit = generationLimit;
        for (int i = 0; i < capacity(); i++) {
            nextFree.set(i, i + 1);
        }
        nextFree.set(capacity() - 1, NO_SLOT);
    }

    public static Result<GenerationalSlots, ScratchError> allocate(ArenaStorage arena, int capacity) {
        return allocate(arena, capacity, Integer.MAX_VALUE);
    }

    /** Package-local generation ceiling allows deterministic exhaustion testing. */
    static Result<GenerationalSlots, ScratchError> allocate(
            ArenaStorage arena, int capacity, int generationLimit) {
        requireNonNull(arena);
        if (generationLimit < 0) {
            throw new IllegalArgumentException("Negative generation ceiling");
        }
        if (capacity <= 0) {
            return err(new InvalidScratchRequest(capacity, Integer.BYTES));
        }
        return arena.allocateBatch(List.of(
                new ArenaColumnRequest(ArenaColumnType.INT, capacity),
                new ArenaColumnRequest(ArenaColumnType.INT, capacity),
                new ArenaColumnRequest(ArenaColumnType.BYTE, capacity)))
                .map(columns -> new GenerationalSlots(columns, generationLimit));
    }

    public int capacity() {
        return generations.length();
    }

    public long byteSize() {
        return generations.byteSize() + nextFree.byteSize() + states.byteSize();
    }

    public int liveCount() {
        checkAccessible();
        return liveCount;
    }

    public int retiredCount() {
        checkAccessible();
        return retiredCount;
    }

    public int availableCount() {
        checkAccessible();
        return capacity() - liveCount - retiredCount;
    }

    /** Returns a packed handle without boxing, or NO_HANDLE when no slot is available. */
    public long tryAcquire() {
        checkAccessible();
        if (freeHead == NO_SLOT) {
            return NO_HANDLE;
        }
        int index = freeHead;
        int generation = generations.get(index);
        freeHead = nextFree.get(index);
        states.set(index, (byte) LIVE);
        liveCount++;
        return ((long) generation << Integer.SIZE) | Integer.toUnsignedLong(index);
    }

    /** Nonnegative index and generation must belong to a live slot in this allocator. */
    public boolean isLive(long handle) {
        checkAccessible();
        int index = (int) handle;
        int generation = (int) (handle >>> Integer.SIZE);
        return index >= 0 && index < capacity() && generation >= 0
                && states.get(index) == LIVE && generations.get(index) == generation;
    }

    /** Resolves a live index to its current packed handle, or NO_HANDLE for an inactive slot. */
    public long handleAt(int index) {
        if (states.get(index) != LIVE) {
            return NO_HANDLE;
        }
        return ((long) generations.get(index) << Integer.SIZE) | Integer.toUnsignedLong(index);
    }

    public boolean isLive(EntityHandle handle) {
        return isLive(requireNonNull(handle).packed());
    }

    /** Rejects stale, invalid and duplicate release. Exhausted generations retire permanently. */
    public boolean release(long handle) {
        if (!isLive(handle)) {
            return false;
        }
        int index = (int) handle;
        int generation = generations.get(index);
        if (generation == generationLimit) {
            states.set(index, (byte) RETIRED);
            retiredCount++;
        } else {
            generations.set(index, generation + 1);
            nextFree.set(index, freeHead);
            states.set(index, (byte) FREE);
            freeHead = index;
        }
        liveCount--;
        return true;
    }

    public boolean release(EntityHandle handle) {
        return release(requireNonNull(handle).packed());
    }

    /** Returns a typed handle only for an existing live packed handle. */
    public EntityHandle requireLive(long handle) {
        if (!isLive(handle)) {
            throw new IllegalArgumentException("Slot handle is not live");
        }
        return new EntityHandle((int) handle, (int) (handle >>> Integer.SIZE));
    }

    private void checkAccessible() {
        states.get(0);
    }
}
