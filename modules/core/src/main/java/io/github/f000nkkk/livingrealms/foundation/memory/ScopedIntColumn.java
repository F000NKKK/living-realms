package io.github.f000nkkk.livingrealms.foundation.memory;

/** Non-owning facade prevents callers from independently closing an owned column. */
final class ScopedIntColumn implements IntColumn {

    private final OwnedIntColumn array;

    ScopedIntColumn(OwnedIntColumn array) {
        this.array = array;
    }

    @Override
    public int length() {
        return array.length();
    }

    @Override
    public long byteSize() {
        return array.byteSize();
    }

    @Override
    public int get(int index) {
        return array.get(index);
    }

    @Override
    public void set(int index, int value) {
        array.set(index, value);
    }
}
