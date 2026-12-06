package io.github.f000nkkk.livingrealms.foundation.memory;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Fixed heap or native region containing multiple aligned columns. No reset or independent column close. */
public final class ArenaStorage {

    private final LinearAllocator allocator;

    ArenaStorage(LinearAllocator allocator) {
        this.allocator = allocator;
    }

    public int capacityBytes() {
        return allocator.capacityBytes();
    }

    public int usedBytes() {
        return allocator.usedBytes();
    }

    public Result<IntColumn, ScratchError> allocateIntColumn(int length) {
        return allocate(length, Integer.BYTES).map(offset -> new ArenaIntColumn(allocator, offset, length));
    }

    public Result<LongColumn, ScratchError> allocateLongColumn(int length) {
        return allocate(length, Long.BYTES).map(offset -> new ArenaLongColumn(allocator, offset, length));
    }

    public Result<FloatColumn, ScratchError> allocateFloatColumn(int length) {
        return allocate(length, Float.BYTES).map(offset -> new ArenaFloatColumn(allocator, offset, length));
    }

    public Result<DoubleColumn, ScratchError> allocateDoubleColumn(int length) {
        return allocate(length, Double.BYTES).map(offset -> new ArenaDoubleColumn(allocator, offset, length));
    }

    public Result<ByteColumn, ScratchError> allocateByteColumn(int length) {
        return allocate(length, Byte.BYTES).map(offset -> new ArenaByteColumn(allocator, offset, length));
    }

    public Result<ShortColumn, ScratchError> allocateShortColumn(int length) {
        return allocate(length, Short.BYTES).map(offset -> new ArenaShortColumn(allocator, offset, length));
    }

    private Result<Integer, ScratchError> allocate(int length, int elementBytes) {
        if (length <= 0 || length > Integer.MAX_VALUE / elementBytes) {
            return err(new InvalidScratchRequest(length, elementBytes));
        }
        int bytes = length * elementBytes;
        int offset = allocator.tryAllocateOffset(bytes, elementBytes);
        if (offset == LinearAllocator.CAPACITY_EXCEEDED) {
            return err(new ScratchCapacityExceeded(bytes, elementBytes, capacityBytes() - usedBytes()));
        }
        return ok(offset);
    }
}
