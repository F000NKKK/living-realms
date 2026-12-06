package io.github.f000nkkk.livingrealms.foundation.memory;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Confined bump allocator. One native allocation, many aligned borrowed regions. */
public final class LinearAllocator {

    public static final int MAX_ALIGNMENT = 64;

    private final Thread owner = Thread.currentThread();
    private final Arena arena;
    private final MemorySegment segment;
    private final int capacity;
    private int used;
    private long generation;
    private boolean closed;

    LinearAllocator(int capacity) {
        this(capacity, (owner, bytes) -> owner.allocate(bytes, MAX_ALIGNMENT));
    }

    LinearAllocator(int capacity, java.util.function.BiFunction<Arena, Integer, MemorySegment> allocation) {
        this.capacity = capacity;
        arena = Arena.ofConfined();
        try {
            segment = requireNonNull(allocation.apply(arena, capacity));
        } catch (RuntimeException | Error failure) {
            arena.close();
            throw failure;
        }
    }

    public int capacityBytes() {
        return capacity;
    }

    public int usedBytes() {
        checkOpen();
        return used;
    }

    public Result<ScratchBlock, ScratchError> allocate(int bytes, int alignment) {
        checkOpen();
        if (bytes <= 0 || alignment <= 0 || alignment > MAX_ALIGNMENT
                || Integer.bitCount(alignment) != 1) {
            return err(new InvalidScratchRequest(bytes, alignment));
        }
        long aligned = ((long) used + alignment - 1) & -((long) alignment);
        long end = aligned + bytes;
        if (end > capacity) {
            return err(new ScratchCapacityExceeded(bytes, alignment, capacity - used));
        }
        Result<ScratchBlock, ScratchError> outcome =
                ok(new ScratchBlock(this, generation, (int) aligned, bytes));
        used = (int) end;
        return outcome;
    }

    /** Invalidates all previous blocks. Contents are unspecified on reuse; callers initialize them. */
    public void reset() {
        checkOpen();
        generation = Math.incrementExact(generation);
        used = 0;
    }

    byte read(long expectedGeneration, int index) {
        checkGeneration(expectedGeneration);
        return segment.get(ValueLayout.JAVA_BYTE, index);
    }

    void write(long expectedGeneration, int index, byte value) {
        checkGeneration(expectedGeneration);
        segment.set(ValueLayout.JAVA_BYTE, index, value);
    }

    void closeOwned() {
        checkOpen();
        arena.close();
        closed = true;
    }

    private void checkGeneration(long expectedGeneration) {
        checkOpen();
        if (generation != expectedGeneration) {
            throw new IllegalStateException("Scratch block belongs to a retired generation");
        }
    }

    private void checkOpen() {
        if (Thread.currentThread() != owner) {
            throw new WrongThreadException();
        }
        if (closed) {
            throw new IllegalStateException("Linear allocator is closed");
        }
    }
}
