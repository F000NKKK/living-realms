package io.github.f000nkkk.livingrealms.foundation.memory;

/** Primitive heap storage with explicit logical lifetime and owner-thread access. */
final class HeapIntArray implements OwnedIntColumn {

    private final Thread owner = Thread.currentThread();
    private final int length;
    private int[] values;

    HeapIntArray(int length) {
        if (length <= 0) {
            throw new IllegalArgumentException("Heap array length must be positive");
        }
        this.length = length;
        values = new int[length];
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
        return accessibleValues()[index];
    }

    @Override
    public void set(int index, int value) {
        accessibleValues()[index] = value;
    }

    private int[] accessibleValues() {
        checkOwner();
        if (values == null) {
            throw new IllegalStateException("Heap column is closed");
        }
        return values;
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new WrongThreadException();
        }
    }

    @Override
    public void close() {
        accessibleValues();
        values = null;
    }
}
