package io.github.f000nkkk.livingrealms.foundation.types;

import static java.util.Objects.requireNonNull;


/** Successful result. */
public record Ok<T, E>(T value) implements Result<T, E> {

    public Ok {
        requireNonNull(value);
    }
}
