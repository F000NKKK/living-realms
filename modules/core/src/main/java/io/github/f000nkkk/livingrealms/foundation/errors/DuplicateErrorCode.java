package io.github.f000nkkk.livingrealms.foundation.errors;

import java.util.Objects;

public record DuplicateErrorCode(ErrorCode code) {

    public DuplicateErrorCode {
        Objects.requireNonNull(code, "code");
    }
}
