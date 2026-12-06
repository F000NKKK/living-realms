package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.checkIndex;
import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;

/** Fixed-width byte records with generation-checked access and zero initialization on acquisition. */
public final class GenerationalSlab {

    private final GenerationalSlots slots;
    private final ByteColumn records;
    private final int recordBytes;

    private GenerationalSlab(ArenaColumns columns, int recordBytes) {
        slots = new GenerationalSlots(columns, Integer.MAX_VALUE);
        records = columns.bytes(3);
        this.recordBytes = recordBytes;
    }

    /** Slot metadata and payload share one atomic arena layout. */
    public static Result<GenerationalSlab, ScratchError> allocate(
            ArenaStorage arena, int capacity, int recordBytes) {
        requireNonNull(arena);
        if (capacity <= 0) {
            return err(new InvalidScratchRequest(capacity, Integer.BYTES));
        }
        if (recordBytes <= 0 || capacity > Integer.MAX_VALUE / recordBytes) {
            return err(new InvalidScratchRequest(recordBytes, Byte.BYTES));
        }
        return arena.allocateBatch(List.of(
                new ArenaColumnRequest(ArenaColumnType.INT, capacity),
                new ArenaColumnRequest(ArenaColumnType.INT, capacity),
                new ArenaColumnRequest(ArenaColumnType.BYTE, capacity),
                new ArenaColumnRequest(ArenaColumnType.BYTE, capacity * recordBytes)))
                .map(columns -> new GenerationalSlab(columns, recordBytes));
    }

    public int capacity() {
        return slots.capacity();
    }

    public int recordBytes() {
        return recordBytes;
    }

    public long byteSize() {
        return slots.byteSize() + records.byteSize();
    }

    public int liveCount() {
        return slots.liveCount();
    }

    public int availableCount() {
        return slots.availableCount();
    }

    public int retiredCount() {
        return slots.retiredCount();
    }

    /** Clears the newly acquired record before returning its handle. */
    public long tryAcquire() {
        long handle = slots.tryAcquire();
        if (handle != GenerationalSlots.NO_HANDLE) {
            int offset = (int) handle * recordBytes;
            for (int i = 0; i < recordBytes; i++) {
                records.set(offset + i, (byte) 0);
            }
        }
        return handle;
    }

    public boolean isLive(long handle) {
        return slots.isLive(handle);
    }

    public boolean release(long handle) {
        return slots.release(handle);
    }

    public byte getByte(long handle, int offset) {
        return records.get(recordOffset(handle, offset));
    }

    public void setByte(long handle, int offset, byte value) {
        records.set(recordOffset(handle, offset), value);
    }

    private int recordOffset(long handle, int offset) {
        if (!slots.isLive(handle)) {
            throw new IllegalArgumentException("Slab handle is not live");
        }
        return (int) handle * recordBytes + checkIndex(offset, recordBytes);
    }
}
