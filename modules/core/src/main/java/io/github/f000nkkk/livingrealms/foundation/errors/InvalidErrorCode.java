package io.github.f000nkkk.livingrealms.foundation.errors;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable;

/** Invalid external identifier; absence is distinct from invalid text. */
public record InvalidErrorCode(Option<String> input) {

    public InvalidErrorCode {
        requireNonNull(input);
    }

    public static InvalidErrorCode fromInput(String input) {
        return new InvalidErrorCode(fromNullable(input));
    }
}
