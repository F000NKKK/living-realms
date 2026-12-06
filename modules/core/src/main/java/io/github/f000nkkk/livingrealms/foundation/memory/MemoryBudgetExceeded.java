package io.github.f000nkkk.livingrealms.foundation.memory;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;

public record MemoryBudgetExceeded(long requestedBytes, long availableBytes) implements MemoryError {

    @Override
    public ErrorDescriptor descriptor() {
        return MemoryErrors.BUDGET_EXCEEDED;
    }
}
