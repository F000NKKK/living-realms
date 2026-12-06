package io.github.f000nkkk.livingrealms.foundation.memory;

/** Borrowed byte region. Valid only until its allocator resets or its scope closes. */
public final class ScratchBlock {

    private final LinearAllocator allocator;
    private final long generation;
    private final int offset;
    private final int length;

    ScratchBlock(LinearAllocator allocator, long generation, int offset, int length) {
        this.allocator = allocator;
        this.generation = generation;
        this.offset = offset;
        this.length = length;
    }

    public int offset() {
        return offset;
    }

    public int length() {
        return length;
    }

    public byte get(int index) {
        return allocator.read(generation, offset + java.util.Objects.checkIndex(index, length));
    }

    public void set(int index, byte value) {
        allocator.write(generation, offset + java.util.Objects.checkIndex(index, length), value);
    }
}
