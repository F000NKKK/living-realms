package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.NoSuchElementException;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;

/** Owner-confined, bounded FIFO ring backed by an LRMS arena column. */
public final class PrimitiveIntQueue {

    private final IntColumn values;
    private int head;
    private int tail;
    private int size;

    private PrimitiveIntQueue(IntColumn values) {
        this.values = values;
    }

    public static Result<PrimitiveIntQueue, ScratchError> allocate(ArenaStorage arena, int capacity) {
        return requireNonNull(arena).allocateIntColumn(capacity).map(PrimitiveIntQueue::new);
    }

    public int capacity() {
        return values.length();
    }

    public long byteSize() {
        return values.byteSize();
    }

    public int size() {
        checkAccessible();
        return size;
    }

    public boolean isEmpty() {
        return size() == 0;
    }

    public boolean isFull() {
        return size() == capacity();
    }

    /** Rejects a full queue without modifying its contents or cursors. */
    public boolean tryOffer(int value) {
        checkAccessible();
        if (size == capacity()) {
            return false;
        }
        values.set(tail, value);
        tail = advance(tail);
        size++;
        return true;
    }

    public int peek() {
        checkAccessible();
        if (size == 0) {
            throw new NoSuchElementException("Queue is empty");
        }
        return values.get(head);
    }

    public int remove() {
        int value = peek();
        head = advance(head);
        size--;
        return value;
    }

    /** A caller-supplied fallback avoids boxing and supports the entire primitive value range. */
    public int pollOr(int fallback) {
        checkAccessible();
        return size == 0 ? fallback : remove();
    }

    /** Logical reset retains the backing allocation. */
    public void clear() {
        checkAccessible();
        head = 0;
        tail = 0;
        size = 0;
    }

    private int advance(int index) {
        int next = index + 1;
        return next == capacity() ? 0 : next;
    }

    private void checkAccessible() {
        values.get(0);
    }
}
