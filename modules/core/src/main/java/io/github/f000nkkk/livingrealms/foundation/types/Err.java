package io.github.f000nkkk.livingrealms.foundation.types;

import static java.util.Objects.requireNonNull;


/** Failed result with structured error data. */
public record Err<T, E>(E error) implements Result<T, E> {

    public Err {
        requireNonNull(error);
    }
}
