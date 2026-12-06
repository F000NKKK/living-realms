package io.github.f000nkkk.livingrealms.foundation.types;

import java.util.Objects;

/** Successful result. */
public record Ok<T, E>(T value) implements Result<T, E> {

    public Ok {
        Objects.requireNonNull(value, "value");
    }
}
