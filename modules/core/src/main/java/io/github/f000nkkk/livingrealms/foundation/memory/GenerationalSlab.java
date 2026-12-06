package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.checkFromIndexSize;
import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;

/** Fixed-width byte records with generation-checked access and zero initialization on acquisition. */
public final class GenerationalSlab {

    private final GenerationalSlots slots;
    private final ArenaByteColumn records;
    private final int recordBytes;

    private GenerationalSlab(ArenaColumns columns, int recordBytes) {
        slots = new GenerationalSlots(columns, Integer.MAX_VALUE);
        records = (ArenaByteColumn) columns.bytes(3);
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
            records.fill(offset, recordBytes, (byte) 0);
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
        return records.get(recordOffset(handle, offset, Byte.BYTES));
    }

    public void setByte(long handle, int offset, byte value) {
        records.set(recordOffset(handle, offset, Byte.BYTES), value);
    }

    public short getShort(long handle, int offset) {
        return records.getShort(recordOffset(handle, offset, Short.BYTES));
    }

    public void setShort(long handle, int offset, short value) {
        records.setShort(recordOffset(handle, offset, Short.BYTES), value);
    }

    public int getInt(long handle, int offset) {
        return records.getInt(recordOffset(handle, offset, Integer.BYTES));
    }

    public void setInt(long handle, int offset, int value) {
        records.setInt(recordOffset(handle, offset, Integer.BYTES), value);
    }

    public long getLong(long handle, int offset) {
        return records.getLong(recordOffset(handle, offset, Long.BYTES));
    }

    public void setLong(long handle, int offset, long value) {
        records.setLong(recordOffset(handle, offset, Long.BYTES), value);
    }

    public float getFloat(long handle, int offset) {
        return records.getFloat(recordOffset(handle, offset, Float.BYTES));
    }

    public void setFloat(long handle, int offset, float value) {
        records.setFloat(recordOffset(handle, offset, Float.BYTES), value);
    }

    public double getDouble(long handle, int offset) {
        return records.getDouble(recordOffset(handle, offset, Double.BYTES));
    }

    public void setDouble(long handle, int offset, double value) {
        records.setDouble(recordOffset(handle, offset, Double.BYTES), value);
    }

    /** Fills a checked range of a live record, including an empty range at its end. */
    public void fill(long handle, int offset, int bytes, byte value) {
        records.fill(recordOffset(handle, offset, bytes), bytes, value);
    }

    /** Overlap-safe copy within this slab; both ranges are validated before any write. */
    public void copy(long source, int sourceOffset, long destination, int destinationOffset, int bytes) {
        int from = recordOffset(source, sourceOffset, bytes);
        int to = recordOffset(destination, destinationOffset, bytes);
        records.copy(from, to, bytes);
    }

    private int recordOffset(long handle, int offset, int width) {
        if (!slots.isLive(handle)) {
            throw new IllegalArgumentException("Slab handle is not live");
        }
        return (int) handle * recordBytes + checkFromIndexSize(offset, width, recordBytes);
    }
}
