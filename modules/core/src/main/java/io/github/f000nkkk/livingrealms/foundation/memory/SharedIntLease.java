package io.github.f000nkkk.livingrealms.foundation.memory;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

import static java.util.Objects.checkIndex;

/** Explicit read lease; close cannot race with a read on this same lease. */
public final class SharedIntLease implements AutoCloseable {

    private final SharedIntSnapshot owner;
    private final int length;
    private MemorySegment data;

    SharedIntLease(SharedIntSnapshot owner, MemorySegment data, int length) {
        this.owner = owner;
        this.data = data;
        this.length = length;
    }

    public int length() {
        return length;
    }

    public synchronized boolean isClosed() {
        return data == null;
    }

    public synchronized int get(int index) {
        if (data == null) {
            throw new IllegalStateException("Read lease is closed");
        }
        return data.getAtIndex(ValueLayout.JAVA_INT, checkIndex(index, length));
    }

    @Override
    public synchronized void close() {
        if (data != null) {
            data = null;
            owner.releaseReader();
        }
    }
}
