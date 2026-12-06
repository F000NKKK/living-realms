package io.github.f000nkkk.livingrealms.foundation.memory;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;

public record InvalidScratchRequest(int bytes, int alignment) implements ScratchError {

    @Override
    public ErrorDescriptor descriptor() {
        return MemoryErrors.INVALID_SCRATCH_REQUEST;
    }
}
