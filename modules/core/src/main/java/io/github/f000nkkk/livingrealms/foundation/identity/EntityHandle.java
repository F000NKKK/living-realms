package io.github.f000nkkk.livingrealms.foundation.identity;

/** Process-local slot and generation. Never persist as citizen identity. */
public record EntityHandle(int index, int generation) {

    public EntityHandle {
        if (index < 0) {
            throw new IllegalArgumentException("Negative slot index");
        }
        if (generation < 0) {
            throw new IllegalArgumentException("Negative generation");
        }
    }

    public long packed() {
        return ((long) generation << Integer.SIZE) | Integer.toUnsignedLong(index);
    }
}
