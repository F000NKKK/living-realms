package io.github.f000nkkk.livingrealms.foundation.memory;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;

public record InvalidMemorySize(long requestedBytes) implements MemoryError {

    @Override
    public ErrorDescriptor descriptor() {
        return MemoryErrors.INVALID_SIZE;
    }
}
