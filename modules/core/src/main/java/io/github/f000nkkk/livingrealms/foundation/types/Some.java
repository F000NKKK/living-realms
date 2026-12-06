package io.github.f000nkkk.livingrealms.foundation.types;

import static java.util.Objects.requireNonNull;


public record Some<T>(T value) implements Option<T> {

    public Some {
        requireNonNull(value);
    }
}
