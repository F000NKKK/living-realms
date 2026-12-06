package io.github.f000nkkk.livingrealms.foundation.memory;

/** Borrowed typed view of an arena-owned region. */
final class ArenaLongColumn implements LongColumn, ArenaRowColumn {

    private final LinearAllocator allocator;
    private final int offset;
    private final int length;

    ArenaLongColumn(LinearAllocator allocator, int offset, int length) {
        this.allocator = allocator;
        this.offset = offset;
        this.length = length;
    }

    @Override
    public int length() {
        return length;
    }

    @Override
    public long byteSize() {
        return (long) length * Long.BYTES;
    }

    @Override
    public long get(int index) {
        return allocator.readLong(offset + java.util.Objects.checkIndex(index, length) * Long.BYTES);
    }

    @Override
    public void set(int index, long value) {
        allocator.writeLong(offset + java.util.Objects.checkIndex(index, length) * Long.BYTES, value);
    }
    @Override
    public void clearRow(int row) {
        set(row, 0L);
    }

    @Override
    public void moveRow(int source, int destination) {
        set(destination, get(source));
    }
    @Override
    public void copyTo(int source, ArenaRowColumn target, int destination) {
        ((ArenaLongColumn) target).set(destination, get(source));
    }
}
