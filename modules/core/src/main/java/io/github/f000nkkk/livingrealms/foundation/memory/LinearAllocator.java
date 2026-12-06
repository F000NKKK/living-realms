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

    /** Primitive status codes for allocation-free admission. Nonnegative results are offsets. */
    public static final int INVALID_REQUEST = -1;
    public static final int CAPACITY_EXCEEDED = -2;

    private final Thread owner = Thread.currentThread();
    private final Arena arena;
    private MemorySegment segment;
    private final int capacity;
    private int used;
    private long generation;
    private boolean closed;

    LinearAllocator(int capacity) {
        this(capacity, (owner, bytes) -> owner.allocate(bytes, MAX_ALIGNMENT));
    }

    LinearAllocator(int capacity, MemoryBackend backend) {
        this(capacity, backend, (owner, bytes) -> owner.allocate(bytes, MAX_ALIGNMENT));
    }

    LinearAllocator(int capacity, java.util.function.BiFunction<Arena, Integer, MemorySegment> allocation) {
        this(capacity, MemoryBackend.NATIVE, allocation);
    }

    private LinearAllocator(int capacity, MemoryBackend backend,
                            java.util.function.BiFunction<Arena, Integer, MemorySegment> allocation) {
        this.capacity = capacity;
        if (backend == MemoryBackend.HEAP) {
            arena = null;
            segment = MemorySegment.ofArray(new byte[capacity]);
        } else {
            arena = Arena.ofConfined();
            try {
                segment = requireNonNull(allocation.apply(arena, capacity));
            } catch (RuntimeException | Error failure) {
                arena.close();
                throw failure;
            }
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
        int offset = candidate(bytes, alignment);
        if (offset == INVALID_REQUEST) {
            return err(new InvalidScratchRequest(bytes, alignment));
        }
        if (offset == CAPACITY_EXCEEDED) {
            return err(new ScratchCapacityExceeded(bytes, alignment, capacity - used));
        }
        Result<ScratchBlock, ScratchError> outcome =
                ok(new ScratchBlock(this, generation, offset, bytes));
        used = offset + bytes;
        return outcome;
    }

    /**
     * Allocation-free admission. Returns an offset or a named negative status.
     * The caller retains its region length and generation as primitive values.
     */
    public int tryAllocateOffset(int bytes, int alignment) {
        checkOpen();
        int offset = candidate(bytes, alignment);
        if (offset >= 0) {
            used = offset + bytes;
        }
        return offset;
    }

    private int candidate(int bytes, int alignment) {
        if (bytes <= 0 || alignment <= 0 || alignment > MAX_ALIGNMENT
                || Integer.bitCount(alignment) != 1) {
            return INVALID_REQUEST;
        }
        long aligned = ((long) used + alignment - 1) & -((long) alignment);
        if (aligned + bytes > capacity) {
            return CAPACITY_EXCEEDED;
        }
        return (int) aligned;
    }

    /** Internal publication of a validated, confined arena layout. */
    void commitPlannedPrefix(int end) {
        checkOpen();
        if (end < used || end > capacity) {
            throw new IllegalArgumentException("Invalid planned prefix");
        }
        used = end;
    }

    public long generation() {
        checkOpen();
        return generation;
    }

    /**
     * Raw scratch access is scoped to the current generation and allocated prefix.
     * Individual region boundaries are a caller contract for this low-level API.
     */
    public byte readByte(long expectedGeneration, int offset) {
        checkGeneration(expectedGeneration);
        return segment.get(ValueLayout.JAVA_BYTE, java.util.Objects.checkIndex(offset, used));
    }

    public void writeByte(long expectedGeneration, int offset, byte value) {
        checkGeneration(expectedGeneration);
        segment.set(ValueLayout.JAVA_BYTE, java.util.Objects.checkIndex(offset, used), value);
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

    int readInt(int offset) {
        checkOpen();
        return segment.get(ValueLayout.JAVA_INT_UNALIGNED, offset);
    }

    void writeInt(int offset, int value) {
        checkOpen();
        segment.set(ValueLayout.JAVA_INT_UNALIGNED, offset, value);
    }

    long readLong(int offset) {
        checkOpen();
        return segment.get(ValueLayout.JAVA_LONG_UNALIGNED, offset);
    }

    void writeLong(int offset, long value) {
        checkOpen();
        segment.set(ValueLayout.JAVA_LONG_UNALIGNED, offset, value);
    }

    /** Internal confined view of an already allocated arena column. */
    MemorySegment floatRegion(int offset, int count) {
        checkOpen();
        return segment.asSlice(offset, (long) count * Float.BYTES);
    }

    float readFloat(int offset) {
        checkOpen();
        return segment.get(ValueLayout.JAVA_FLOAT_UNALIGNED, offset);
    }

    void writeFloat(int offset, float value) {
        checkOpen();
        segment.set(ValueLayout.JAVA_FLOAT_UNALIGNED, offset, value);
    }

    double readDouble(int offset) {
        checkOpen();
        return segment.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, offset);
    }

    void writeDouble(int offset, double value) {
        checkOpen();
        segment.set(ValueLayout.JAVA_DOUBLE_UNALIGNED, offset, value);
    }

    byte readByte(int offset) {
        checkOpen();
        return segment.get(ValueLayout.JAVA_BYTE, offset);
    }

    void writeByte(int offset, byte value) {
        checkOpen();
        segment.set(ValueLayout.JAVA_BYTE, offset, value);
    }

    short readShort(int offset) {
        checkOpen();
        return segment.get(ValueLayout.JAVA_SHORT_UNALIGNED, offset);
    }

    void writeShort(int offset, short value) {
        checkOpen();
        segment.set(ValueLayout.JAVA_SHORT_UNALIGNED, offset, value);
    }

    void fill(int offset, int bytes, byte value) {
        checkOpen();
        segment.asSlice(offset, bytes).fill(value);
    }

    void copy(int source, int destination, int bytes) {
        checkOpen();
        MemorySegment.copy(segment, source, segment, destination, bytes);
    }

    void closeOwned() {
        checkOpen();
        if (arena != null) {
            arena.close();
        }
        segment = null;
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
