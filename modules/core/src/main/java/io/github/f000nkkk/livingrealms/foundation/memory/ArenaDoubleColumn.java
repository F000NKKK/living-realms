package io.github.f000nkkk.livingrealms.foundation.memory;

/** Borrowed typed view of an arena-owned region. */
final class ArenaDoubleColumn implements DoubleColumn, ArenaRowColumn {

    private final LinearAllocator allocator;
    private final int offset;
    private final int length;

    ArenaDoubleColumn(LinearAllocator allocator, int offset, int length) {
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
        return (long) length * Double.BYTES;
    }

    @Override
    public double get(int index) {
        return allocator.readDouble(offset + java.util.Objects.checkIndex(index, length) * Double.BYTES);
    }

    @Override
    public void set(int index, double value) {
        allocator.writeDouble(offset + java.util.Objects.checkIndex(index, length) * Double.BYTES, value);
    }
    @Override
    public void clearRow(int row) {
        set(row, 0.0);
    }

    @Override
    public void moveRow(int source, int destination) {
        set(destination, get(source));
    }
    @Override
    public void copyTo(int source, ArenaRowColumn target, int destination) {
        ((ArenaDoubleColumn) target).set(destination, get(source));
    }
}
