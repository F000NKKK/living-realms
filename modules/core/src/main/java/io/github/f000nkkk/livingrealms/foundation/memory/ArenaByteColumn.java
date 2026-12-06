package io.github.f000nkkk.livingrealms.foundation.memory;

/** Borrowed typed view of an arena-owned region. */
final class ArenaByteColumn implements ByteColumn, ArenaRowColumn {

    private final LinearAllocator allocator;
    private final int offset;
    private final int length;

    ArenaByteColumn(LinearAllocator allocator, int offset, int length) {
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
        return length;
    }

    @Override
    public byte get(int index) {
        return allocator.readByte(offset + java.util.Objects.checkIndex(index, length));
    }

    @Override
    public void set(int index, byte value) {
        allocator.writeByte(offset + java.util.Objects.checkIndex(index, length), value);
    }
    short getShort(int index) {
        return allocator.readShort(offset + java.util.Objects.checkFromIndexSize(index, Short.BYTES, length));
    }

    void setShort(int index, short value) {
        allocator.writeShort(offset + java.util.Objects.checkFromIndexSize(index, Short.BYTES, length), value);
    }

    int getInt(int index) {
        return allocator.readInt(offset + java.util.Objects.checkFromIndexSize(index, Integer.BYTES, length));
    }

    void setInt(int index, int value) {
        allocator.writeInt(offset + java.util.Objects.checkFromIndexSize(index, Integer.BYTES, length), value);
    }

    long getLong(int index) {
        return allocator.readLong(offset + java.util.Objects.checkFromIndexSize(index, Long.BYTES, length));
    }

    void setLong(int index, long value) {
        allocator.writeLong(offset + java.util.Objects.checkFromIndexSize(index, Long.BYTES, length), value);
    }

    float getFloat(int index) {
        return allocator.readFloat(offset + java.util.Objects.checkFromIndexSize(index, Float.BYTES, length));
    }

    void setFloat(int index, float value) {
        allocator.writeFloat(offset + java.util.Objects.checkFromIndexSize(index, Float.BYTES, length), value);
    }

    double getDouble(int index) {
        return allocator.readDouble(offset + java.util.Objects.checkFromIndexSize(index, Double.BYTES, length));
    }

    void setDouble(int index, double value) {
        allocator.writeDouble(offset + java.util.Objects.checkFromIndexSize(index, Double.BYTES, length), value);
    }

    void fill(int index, int bytes, byte value) {
        allocator.fill(offset + java.util.Objects.checkFromIndexSize(index, bytes, length), bytes, value);
    }

    void copy(int source, int destination, int bytes) {
        int from = offset + java.util.Objects.checkFromIndexSize(source, bytes, length);
        int to = offset + java.util.Objects.checkFromIndexSize(destination, bytes, length);
        allocator.copy(from, to, bytes);
    }
    @Override
    public void clearRow(int row) {
        set(row, (byte) 0);
    }

    @Override
    public void moveRow(int source, int destination) {
        set(destination, get(source));
    }
    @Override
    public void copyTo(int source, ArenaRowColumn target, int destination) {
        ((ArenaByteColumn) target).set(destination, get(source));
    }
}
