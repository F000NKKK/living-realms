package io.github.f000nkkk.livingrealms.foundation.memory;

import java.lang.foreign.MemorySegment;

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
public abstract class FloatKernels {
    FloatKernels() {}

    public enum Mode { SCALAR, VECTOR }
    public enum Unavailable { VECTOR_MODULE_NOT_RESOLVED, VECTOR_PROVIDER_MISSING, WRONG_PROVIDER }

    public abstract Mode mode();

    // Only the trusted LRMS package and its optional companion implement these hooks.
    abstract void addRegion(MemorySegment target, int count, float delta);

    abstract void addScaledRegion(MemorySegment target, MemorySegment source, int count, float scale);

    public final void add(GenerationalComponentStorage storage, int field, float delta) {
        int count = storage.size();
        addRegion(storage.floatPrefix(field, count), count, delta);
    }

    public final void addScaled(GenerationalComponentStorage storage, int targetField, int sourceField, float scale) {
        int count = storage.size();
        var target = storage.floatPrefix(targetField, count);
        var source = storage.floatPrefix(sourceField, count);
        addScaledRegion(target, source, count, scale);
    }

    /** Ordered double accumulation is deliberately scalar for both implementations. */
    public final double sum(GenerationalComponentStorage storage, int field) {
        return storage.sumFloat(field);
    }

    public static FloatKernels scalar() {
        return Scalar.INSTANCE;
    }

    /**
     * Explicit selection using a trusted, already installed companion.
     * No reflection, auto-loading, CPU instruction guessing or silent fallback.
     */
    public static Result<FloatKernels, Unavailable> select(Mode requested, JvmCapabilities capabilities,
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

    private static final class Scalar extends FloatKernels {
        private static final Scalar INSTANCE = new Scalar();

        @Override public Mode mode() { return Mode.SCALAR; }

        @Override
        void addRegion(MemorySegment target, int count, float delta) {
            DenseFloatOperations.add(target, 0, count, delta);
        }

        @Override
        void addScaledRegion(MemorySegment target, MemorySegment source, int count, float scale) {
            DenseFloatOperations.addScaled(target, source, 0, count, scale);
        }
    }
}
