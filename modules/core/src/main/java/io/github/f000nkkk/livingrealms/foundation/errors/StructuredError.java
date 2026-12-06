package io.github.f000nkkk.livingrealms.foundation.errors;

/** Error data, not a Throwable. Payloads remain feature-specific records. */
public interface StructuredError {

    ErrorDescriptor descriptor();
}
