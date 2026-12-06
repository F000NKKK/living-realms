package io.github.f000nkkk.livingrealms.foundation.memory;

/** Built-in primitive storage factories. Accounting and ownership are enforced by MemoryScope. */
final class MemoryAllocator {

    private MemoryAllocator() {
    }

    static OwnedIntColumn allocateInt(MemoryBackend backend, int length) {
        return switch (backend) {
            case HEAP -> new HeapIntArray(length);
            case NATIVE -> new NativeIntArray(length);
        };
    }
}
