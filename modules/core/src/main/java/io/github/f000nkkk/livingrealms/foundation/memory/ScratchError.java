package io.github.f000nkkk.livingrealms.foundation.memory;

import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;

public sealed interface ScratchError extends StructuredError permits InvalidScratchRequest, ScratchCapacityExceeded {
}
