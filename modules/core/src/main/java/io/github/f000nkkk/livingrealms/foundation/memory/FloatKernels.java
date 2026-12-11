package io.github.f000nkkk.livingrealms.foundation.memory;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.JvmCapabilities;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Trusted bulk-kernel port. Selection is cold; implementations operate on the
 * existing owner-confined storage and never export raw memory segments.
 * Mutations are not retried through another implementation after failure.
 */
public interface FloatKernels {
    enum Mode { SCALAR, VECTOR }
    enum Unavailable { VECTOR_MODULE_NOT_RESOLVED, VECTOR_PROVIDER_MISSING, WRONG_PROVIDER }

    Mode mode();

    void add(GenerationalComponentStorage storage, int field, float delta);

    void addScaled(GenerationalComponentStorage storage, int targetField, int sourceField, float scale);

    /** Ordered double accumulation is deliberately scalar for both implementations. */
    default double sum(GenerationalComponentStorage storage, int field) {
        return storage.sumFloat(field);
    }

    static FloatKernels scalar() {
        return Scalar.INSTANCE;
    }

    /**
     * Explicit selection using a trusted, already installed companion.
     * No reflection, auto-loading, CPU instruction guessing or silent fallback.
     */
    static Result<FloatKernels, Unavailable> select(Mode requested, JvmCapabilities capabilities,
            Option<FloatKernels> vector) {
        requireNonNull(requested);
        requireNonNull(capabilities);
        requireNonNull(vector);
        if (requested == Mode.SCALAR) return ok(scalar());
        if (!capabilities.vectorModuleResolved()) return err(Unavailable.VECTOR_MODULE_NOT_RESOLVED);
        if (vector.isNone()) return err(Unavailable.VECTOR_PROVIDER_MISSING);
        var provider = vector.toOptional().orElseThrow();
        if (provider.mode() != Mode.VECTOR) return err(Unavailable.WRONG_PROVIDER);
        return ok(provider);
    }

    enum Scalar implements FloatKernels {
        INSTANCE;

        @Override public Mode mode() { return Mode.SCALAR; }

        @Override
        public void add(GenerationalComponentStorage storage, int field, float delta) {
            storage.addFloat(field, delta);
        }

        @Override
        public void addScaled(GenerationalComponentStorage storage, int targetField, int sourceField, float scale) {
            storage.addScaledFloat(targetField, sourceField, scale);
        }
    }
}
