package io.github.f000nkkk.livingrealms.foundation.errors;

import java.util.Objects;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Stable namespaced error identifier. */
public record ErrorCode(String value) {

    public ErrorCode {
        Objects.requireNonNull(value, "value");
        if (!NamespacedId.isValid(value)) {
            throw new IllegalArgumentException("Invalid trusted error code: " + value);
        }
    }

    /** Parses untrusted input without exceptions for invalid syntax. */
    public static Result<ErrorCode, InvalidErrorCode> parse(String value) {
        if (value == null || !FORMAT.matcher(value).matches()) {
            return err(InvalidErrorCode.fromInput(value));
        }
        return ok(new ErrorCode(value));
    }
}
