package io.github.f000nkkk.livingrealms.foundation.memory;

/** Borrowed typed view of an arena-owned region. */
final class ArenaByteColumn implements ByteColumn {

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
        return (long) length * Byte.BYTES;
    }

    @Override
    public byte get(int index) {
        return allocator.readByte(offset + java.util.Objects.checkIndex(index, length) * Byte.BYTES);
    }

    @Override
    public void set(int index, byte value) {
        allocator.writeByte(offset + java.util.Objects.checkIndex(index, length) * Byte.BYTES, value);
    }
}
