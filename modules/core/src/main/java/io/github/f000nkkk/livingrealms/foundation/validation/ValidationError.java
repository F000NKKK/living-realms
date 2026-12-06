package io.github.f000nkkk.livingrealms.foundation.validation;

import java.util.Objects;

import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;

/** A typed violation associated with a specific input location. */
public record ValidationError<E extends StructuredError>(ValidationPath path, E error) {

    public ValidationError {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(error, "error");
    }
}
