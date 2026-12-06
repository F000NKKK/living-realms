package io.github.f000nkkk.livingrealms.foundation.errors;

import java.util.Objects;

/** Safe, stable metadata for a typed error variant. */
public record ErrorDescriptor(ErrorCode code, ErrorCategory category, String messageKey) {

    public ErrorDescriptor {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(messageKey, "messageKey");
        if (messageKey.isBlank()) {
            throw new IllegalArgumentException("Empty localization key");
        }
    }
}
