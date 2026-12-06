package io.github.f000nkkk.livingrealms.foundation.types;

import java.util.Objects;

public record Some<T>(T value) implements Option<T> {

    public Some {
        Objects.requireNonNull(value, "value");
    }
}
