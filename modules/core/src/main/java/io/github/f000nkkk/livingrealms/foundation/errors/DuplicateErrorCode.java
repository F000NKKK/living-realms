package io.github.f000nkkk.livingrealms.foundation.errors;

import static java.util.Objects.requireNonNull;


public record DuplicateErrorCode(ErrorCode code) {

    public DuplicateErrorCode {
        requireNonNull(code);
    }
}
