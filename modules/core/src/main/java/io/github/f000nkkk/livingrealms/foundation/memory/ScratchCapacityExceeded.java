package io.github.f000nkkk.livingrealms.foundation.memory;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;

public record ScratchCapacityExceeded(int bytes, int alignment, int remainingBytes) implements ScratchError {

    @Override
    public ErrorDescriptor descriptor() {
        return MemoryErrors.SCRATCH_CAPACITY_EXCEEDED;
    }
}
