package io.github.f000nkkk.livingrealms.foundation.types;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Presence or normal absence of a non-null value. */
public sealed interface Option<T> permits Some, None {

    default boolean isSome() {
        return this instanceof Some<?>;
    }

    default boolean isNone() {
        return !isSome();
    }

    default boolean isSomeAnd(Predicate<? super T> predicate) {
        return match(predicate::test, () -> false);
    }

    default <U> Option<U> map(Function<? super T, ? extends U> mapper) {
        return match(value -> some(mapper.apply(value)), () -> none());
    }

    default <U> Option<U> andThen(Function<? super T, ? extends Option<U>> mapper) {
        return match(value -> Objects.requireNonNull(mapper.apply(value)), () -> none());
    }

    default Option<T> filter(Predicate<? super T> predicate) {
        return match(value -> predicate.test(value) ? this : none(), () -> this);
    }

    default Option<T> orElse(Supplier<? extends Option<T>> fallback) {
        return match(value -> this, () -> Objects.requireNonNull(fallback.get()));
    }

    default <U> U match(Function<? super T, ? extends U> onSome,
                        Supplier<? extends U> onNone) {
        return switch (this) {
            case Some<T>(var value) -> onSome.apply(value);
            case None<T> ignored -> onNone.get();
        };
    }

    default Option<T> inspect(Consumer<? super T> observer) {
        if (this instanceof Some<T>(var value)) {
            observer.accept(value);
        }
        return this;
    }

    default T unwrapOr(T fallback) {
        return match(Function.identity(), () -> Objects.requireNonNull(fallback));
    }

    default T unwrapOrElse(Supplier<? extends T> fallback) {
        return match(Function.identity(), () -> Objects.requireNonNull(fallback.get()));
    }

    default <E> Result<T, E> okOr(E error) {
        return match(Ok::new, () -> new Err<>(error));
    }

    default <E> Result<T, E> okOrElse(Supplier<? extends E> error) {
        return match(Ok::new, () -> new Err<>(error.get()));
    }

    default Optional<T> toOptional() {
        return match(Optional::of, Optional::empty);
    }
}
