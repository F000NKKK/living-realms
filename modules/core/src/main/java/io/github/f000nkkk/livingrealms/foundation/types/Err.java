package io.github.f000nkkk.livingrealms.foundation.types;

import java.util.Objects;

/** Failed result with structured error data. */
public record Err<T, E>(E error) implements Result<T, E> {

    public Err {
        Objects.requireNonNull(error, "error");
    }
}
