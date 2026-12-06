package io.github.f000nkkk.livingrealms.foundation.errors;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Immutable descriptor snapshot. Registration returns a new snapshot. */
public final class ErrorRegistry {

    private final Map<ErrorCode, ErrorDescriptor> descriptors;

    private ErrorRegistry(Map<ErrorCode, ErrorDescriptor> descriptors) {
        this.descriptors = Map.copyOf(descriptors);
    }

    public static ErrorRegistry empty() {
        return new ErrorRegistry(Map.of());
    }

    public Option<ErrorDescriptor> find(ErrorCode code) {
        return fromNullable(descriptors.get(Objects.requireNonNull(code, "code")));
    }

    public Result<ErrorRegistry, DuplicateErrorCode> register(ErrorDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        if (descriptors.containsKey(descriptor.code())) {
            return err(new DuplicateErrorCode(descriptor.code()));
        }
        var copy = new HashMap<>(descriptors);
        copy.put(descriptor.code(), descriptor);
        return ok(new ErrorRegistry(copy));
    }

    public int size() {
        return descriptors.size();
    }
}
