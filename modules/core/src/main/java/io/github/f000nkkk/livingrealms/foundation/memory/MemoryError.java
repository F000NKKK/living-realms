package io.github.f000nkkk.livingrealms.foundation.memory;

import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;

public sealed interface MemoryError extends StructuredError permits InvalidMemorySize, MemoryBudgetExceeded {
}
