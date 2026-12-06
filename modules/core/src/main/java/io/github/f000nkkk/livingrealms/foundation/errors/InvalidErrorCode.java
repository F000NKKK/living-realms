package io.github.f000nkkk.livingrealms.foundation.errors;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable;

/** Invalid external identifier; absence is distinct from invalid text. */
public record InvalidErrorCode(Option<String> input) {

    public InvalidErrorCode {
        java.util.Objects.requireNonNull(input, "input");
    }

    public static InvalidErrorCode fromInput(String input) {
        return new InvalidErrorCode(fromNullable(input));
    }
}
