package io.github.f000nkkk.livingrealms.foundation.memory;

/** Borrowed typed view of an arena-owned region. */
final class ArenaShortColumn implements ShortColumn, ArenaRowColumn {

    private final LinearAllocator allocator;
    private final int offset;
    private final int length;

    ArenaShortColumn(LinearAllocator allocator, int offset, int length) {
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
        return (long) length * Short.BYTES;
    }

    @Override
    public short get(int index) {
        return allocator.readShort(offset + java.util.Objects.checkIndex(index, length) * Short.BYTES);
    }

    @Override
    public void set(int index, short value) {
        allocator.writeShort(offset + java.util.Objects.checkIndex(index, length) * Short.BYTES, value);
    }
    @Override
    public void clearRow(int row) {
        set(row, (short) 0);
    }

    @Override
    public void moveRow(int source, int destination) {
        set(destination, get(source));
    }
    @Override
    public void copyTo(int source, ArenaRowColumn target, int destination) {
        ((ArenaShortColumn) target).set(destination, get(source));
    }
}
