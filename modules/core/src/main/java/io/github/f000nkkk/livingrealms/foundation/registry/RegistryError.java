package io.github.f000nkkk.livingrealms.foundation.registry;

import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;

public sealed interface RegistryError extends StructuredError
        permits DuplicateRegistryEntry, RegistryRevisionConflict, RegistryRevisionExhausted {
}
