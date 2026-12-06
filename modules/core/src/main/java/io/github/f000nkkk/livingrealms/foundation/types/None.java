package io.github.f000nkkk.livingrealms.foundation.types;

/** Stateless absence. All instances represent the same value. */
public record None<T>() implements Option<T> {

    private static final None<?> INSTANCE = new None<>();

    @SuppressWarnings("unchecked")
    public static <T> None<T> instance() {
        // No value of T is stored or exposed.
        return (None<T>) INSTANCE;
    }
}
