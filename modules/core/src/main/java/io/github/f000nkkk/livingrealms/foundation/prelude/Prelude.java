package io.github.f000nkkk.livingrealms.foundation.prelude;

import java.util.Optional;

import io.github.f000nkkk.livingrealms.foundation.types.Err;
import io.github.f000nkkk.livingrealms.foundation.types.None;
import io.github.f000nkkk.livingrealms.foundation.types.Ok;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Some;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

import static java.util.Objects.requireNonNull;

/** Java-style factories for Foundation algebraic types. */
public final class Prelude {

    private Prelude() {
    }

    public static <T, E> Result<T, E> ok(T value) {
        return new Ok<>(value);
    }

    public static <E> Result<Unit, E> ok() {
        return new Ok<>(Unit.INSTANCE);
    }

    public static <T, E> Result<T, E> err(E error) {
        return new Err<>(error);
    }

    public static <T> Option<T> some(T value) {
        return new Some<>(value);
    }

    public static <T> Option<T> none() {
        return None.instance();
    }

    public static <T> Option<T> fromNullable(T value) {
        return value == null ? none() : some(value);
    }

    public static <T> Option<T> fromOptional(Optional<? extends T> value) {
        requireNonNull(value);
        return value.isPresent() ? some(value.get()) : none();
    }
}
