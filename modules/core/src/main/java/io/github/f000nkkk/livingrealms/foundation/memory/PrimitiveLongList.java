package io.github.f000nkkk.livingrealms.foundation.memory;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.checkIndex;
import static java.util.Objects.requireNonNull;

/** Fixed-capacity primitive list; allocation and lifetime belong to its LRMS arena. */
public final class PrimitiveLongList {

    private final LongColumn values;
    private int size;

    private PrimitiveLongList(LongColumn values) {
        this.values = values;
    }

    public static Result<PrimitiveLongList, ScratchError> allocate(ArenaStorage arena, int capacity) {
        return requireNonNull(arena).allocateLongColumn(capacity).map(PrimitiveLongList::new);
    }

    public int capacity() {
        return values.length();
    }

    public int size() {
        checkAccessible();
        return size;
    }

    public boolean isEmpty() {
        return size() == 0;
    }

    public long byteSize() {
        return values.byteSize();
    }

    public long get(int index) {
        return values.get(checkIndex(index, size));
    }

    public void set(int index, long value) {
        values.set(checkIndex(index, size), value);
    }

    /** Returns false without modifying storage when full. */
    public boolean tryAdd(long value) {
        checkAccessible();
        if (size == capacity()) {
            return false;
        }
        values.set(size, value);
        size++;
        return true;
    }

    /** Ordered insertion; no mutation when capacity is exhausted. */
    public boolean tryInsert(int index, long value) {
        checkAccessible();
        if (index < 0 || index > size) {
            throw new IndexOutOfBoundsException(index);
        }
        if (size == capacity()) {
            return false;
        }
        for (int i = size; i > index; i--) {
            values.set(i, values.get(i - 1));
        }
        values.set(index, value);
        size++;
        return true;
    }

    /** Ordered removal shifts the remaining suffix. */
    public long removeAt(int index) {
        long removed = get(index);
        for (int i = index; i < size - 1; i++) {
            values.set(i, values.get(i + 1));
        }
        size--;
        return removed;
    }

    /** Constant-time removal; remaining elements may change order. */
    public long swapRemove(int index) {
        long removed = get(index);
        int last = size - 1;
        values.set(index, values.get(last));
        size = last;
        return removed;
    }

    public long removeLast() {
        return swapRemove(size - 1);
    }

    /** Logical reset; old contents are inaccessible through this list. */
    public void clear() {
        checkAccessible();
        size = 0;
    }

    private void checkAccessible() {
        values.get(0);
    }
}
