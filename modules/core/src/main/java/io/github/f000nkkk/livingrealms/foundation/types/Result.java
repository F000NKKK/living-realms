package io.github.f000nkkk.livingrealms.foundation.types;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** A non-null success value or a typed, non-null failure. */
public sealed interface Result<T, E> permits Ok, Err {

    default boolean isOk() {
        return this instanceof Ok<?, ?>;
    }

    default boolean isErr() {
        return !isOk();
    }

    default boolean isOkAnd(Predicate<? super T> predicate) {
        return match(predicate::test, error -> false);
    }

    default boolean isErrAnd(Predicate<? super E> predicate) {
        return match(value -> false, predicate::test);
    }

    default <U> Result<U, E> map(Function<? super T, ? extends U> mapper) {
        return match(value -> new Ok<>(mapper.apply(value)), Err::new);
    }

    default <F> Result<T, F> mapErr(Function<? super E, ? extends F> mapper) {
        return match(Ok::new, error -> new Err<>(mapper.apply(error)));
    }

    default <U> Result<U, E> andThen(Function<? super T, ? extends Result<U, E>> mapper) {
        return match(value -> Objects.requireNonNull(mapper.apply(value)), Err::new);
    }

    default <F> Result<T, F> orElse(Function<? super E, ? extends Result<T, F>> fallback) {
        return match(Ok::new, error -> Objects.requireNonNull(fallback.apply(error)));
    }

    default <U> U match(Function<? super T, ? extends U> onOk,
                        Function<? super E, ? extends U> onErr) {
        return switch (this) {
            case Ok<T, E>(var value) -> onOk.apply(value);
            case Err<T, E>(var error) -> onErr.apply(error);
        };
    }

    default Result<T, E> inspect(Consumer<? super T> observer) {
        if (this instanceof Ok<T, E>(var value)) {
            observer.accept(value);
        }
        return this;
    }

    default Result<T, E> inspectErr(Consumer<? super E> observer) {
        if (this instanceof Err<T, E>(var error)) {
            observer.accept(error);
        }
        return this;
    }

    default T unwrapOr(T fallback) {
        return match(Function.identity(), error -> Objects.requireNonNull(fallback));
    }

    default T unwrapOrElse(Function<? super E, ? extends T> fallback) {
        return match(Function.identity(), error -> Objects.requireNonNull(fallback.apply(error)));
    }

    default Option<T> ok() {
        return match(value -> some(value), error -> none());
    }

    default Option<E> err() {
        return match(value -> none(), error -> some(error));
    }
}
