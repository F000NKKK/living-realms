package io.github.f000nkkk.livingrealms.foundation.memory;

/** Borrowed typed view of an arena-owned region. */
final class ArenaIntColumn implements IntColumn {

    private final LinearAllocator allocator;
    private final int offset;
    private final int length;

    ArenaIntColumn(LinearAllocator allocator, int offset, int length) {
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
        return (long) length * Integer.BYTES;
    }

    @Override
    public int get(int index) {
        return allocator.readInt(offset + java.util.Objects.checkIndex(index, length) * Integer.BYTES);
    }

    @Override
    public void set(int index, int value) {
        allocator.writeInt(offset + java.util.Objects.checkIndex(index, length) * Integer.BYTES, value);
    }
}
