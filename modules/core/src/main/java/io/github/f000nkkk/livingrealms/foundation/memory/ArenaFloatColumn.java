package io.github.f000nkkk.livingrealms.foundation.memory;

/** Borrowed typed view of an arena-owned region. */
final class ArenaFloatColumn implements FloatColumn, ArenaRowColumn {

    private final LinearAllocator allocator;
    private final int offset;
    private final int length;

    ArenaFloatColumn(LinearAllocator allocator, int offset, int length) {
        this.allocator = allocator;
        this.offset = offset;
        this.length = length;
    }

    java.lang.foreign.MemorySegment prefix(int count) {
        java.util.Objects.checkFromIndexSize(0, count, length);
        return allocator.floatRegion(offset, count);
    }

    @Override
    public int length() {
        return length;
    }

    @Override
    public long byteSize() {
        return (long) length * Float.BYTES;
    }

    @Override
    public float get(int index) {
        return allocator.readFloat(offset + java.util.Objects.checkIndex(index, length) * Float.BYTES);
    }

    @Override
    public void set(int index, float value) {
        allocator.writeFloat(offset + java.util.Objects.checkIndex(index, length) * Float.BYTES, value);
    }
    @Override
    public void clearRow(int row) {
        set(row, 0.0f);
    }

    @Override
    public void moveRow(int source, int destination) {
        set(destination, get(source));
    }
    @Override
    public void copyTo(int source, ArenaRowColumn target, int destination) {
        ((ArenaFloatColumn) target).set(destination, get(source));
    }
}
