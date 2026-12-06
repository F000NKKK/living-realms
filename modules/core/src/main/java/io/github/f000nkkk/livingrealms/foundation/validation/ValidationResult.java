package io.github.f000nkkk.livingrealms.foundation.validation;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Accumulates independent validation failures in encounter order. */
public record ValidationResult<E extends StructuredError>(List<ValidationError<E>> violations) {

    public ValidationResult {
        violations = List.copyOf(violations);
    }

    public static <E extends StructuredError> ValidationResult<E> valid() {
        return new ValidationResult<>(List.of());
    }

    public boolean isValid() {
        return violations.isEmpty();
    }

    public ValidationResult<E> add(ValidationError<E> violation) {
        requireNonNull(violation);
        var copy = new ArrayList<>(violations);
        copy.add(violation);
        return new ValidationResult<>(copy);
    }

    public ValidationResult<E> combine(ValidationResult<E> other) {
        var copy = new ArrayList<>(violations);
        copy.addAll(other.violations);
        return new ValidationResult<>(copy);
    }

    public Result<Unit, List<ValidationError<E>>> toResult() {
        return isValid() ? ok() : err(violations);
    }
}
