package io.github.f000nkkk.livingrealms.foundation.errors;

import static java.util.Objects.requireNonNull;


/** Safe, stable metadata for a typed error variant. */
public record ErrorDescriptor(ErrorCode code, ErrorCategory category, String messageKey) {

    public ErrorDescriptor {
        requireNonNull(code);
        requireNonNull(category);
        requireNonNull(messageKey);
        if (messageKey.isBlank()) {
            throw new IllegalArgumentException("Empty localization key");
        }
    }
}
