package io.github.f000nkkk.livingrealms.foundation.memory;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

/** Fixed-size native primitive column with confined, explicitly owned lifetime. */
public final class NativeIntArray implements AutoCloseable {

    private final Arena arena;
    private final MemorySegment segment;
    private final int length;

    public NativeIntArray(int length) {
        if (length <= 0) {
            throw new IllegalArgumentException("Native array length must be positive");
        }
        this.length = length;
        arena = Arena.ofConfined();
        try {
            segment = arena.allocate(ValueLayout.JAVA_INT, length);
        } catch (RuntimeException | Error failure) {
            arena.close();
            throw failure;
        }
    }

    public int length() {
        return length;
    }

    public long byteSize() {
        return segment.byteSize();
    }

    public int get(int index) {
        return segment.getAtIndex(ValueLayout.JAVA_INT, index);
    }

    public void set(int index, int value) {
        segment.setAtIndex(ValueLayout.JAVA_INT, index, value);
    }

    /** Must be called by the owning thread, exactly once. */
    @Override
    public void close() {
        arena.close();
    }
}
