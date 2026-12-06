package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.checkIndex;
import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;

/** Bounded dense set of nonnegative entity indices. Dense order is unstable on removal. */
public final class PrimitiveSparseSet {

    public static final int ABSENT = -1;

    private final IntColumn sparse;
    private final IntColumn dense;
    private int size;

    private PrimitiveSparseSet(ArenaColumns columns) {
        this(columns.ints(0), columns.ints(1));
    }

    PrimitiveSparseSet(IntColumn sparse, IntColumn dense) {
        this.sparse = sparse;
        this.dense = dense;
    }

    /** Allocates both columns atomically. Dense capacity may be smaller than the index universe. */
    public static Result<PrimitiveSparseSet, ScratchError> allocate(
            ArenaStorage arena, int universeSize, int capacity) {
        requireNonNull(arena);
        if (universeSize <= 0) {
            return err(new InvalidScratchRequest(universeSize, Integer.BYTES));
        }
        if (capacity <= 0 || capacity > universeSize) {
            return err(new InvalidScratchRequest(capacity, Integer.BYTES));
        }
        return arena.allocateBatch(List.of(
                new ArenaColumnRequest(ArenaColumnType.INT, universeSize),
                new ArenaColumnRequest(ArenaColumnType.INT, capacity)))
                .map(PrimitiveSparseSet::new);
    }

    public int universeSize() {
        return sparse.length();
    }

    public int capacity() {
        return dense.length();
    }

    public long byteSize() {
        return sparse.byteSize() + dense.byteSize();
    }

    public int size() {
        sparse.get(0);
        return size;
    }

    /** Sparse entries may be stale; validate against the current dense prefix. */
    public int indexOf(int entity) {
        int index = sparse.get(checkIndex(entity, universeSize()));
        if (index >= size || dense.get(index) != entity) {
            return ABSENT;
        }
        return index;
    }

    public boolean contains(int entity) {
        return indexOf(entity) != ABSENT;
    }

    public int entityAt(int index) {
        return dense.get(checkIndex(index, size));
    }

    /** Returns the existing/new dense index, or ABSENT if full and the entity is absent. */
    public int tryAdd(int entity) {
        int existing = indexOf(entity);
        if (existing != ABSENT) {
            return existing;
        }
        if (size == capacity()) {
            return ABSENT;
        }
        int index = size;
        dense.set(index, entity);
        sparse.set(entity, index);
        size++;
        return index;
    }

    /**
     * Removes an entity and returns its former dense index, or ABSENT.
     * If that index is below the new size, entityAt(index) is the moved last entity.
     * Parallel component columns must perform the same swap removal.
     */
    public int remove(int entity) {
        int index = indexOf(entity);
        if (index == ABSENT) {
            return ABSENT;
        }
        int last = size - 1;
        int moved = dense.get(last);
        dense.set(index, moved);
        sparse.set(moved, index);
        size = last;
        return index;
    }

    /** Constant-time logical reset; no sentinel initialization or array clearing required. */
    public void clear() {
        sparse.get(0);
        size = 0;
    }
}
