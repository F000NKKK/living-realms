package io.github.f000nkkk.livingrealms.foundation.validation;


import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;

import static java.util.Objects.requireNonNull;

/** A typed violation associated with a specific input location. */
public record ValidationError<E extends StructuredError>(ValidationPath path, E error) {

    public ValidationError {
        requireNonNull(path);
        requireNonNull(error);
    }
}
