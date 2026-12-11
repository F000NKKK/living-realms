package io.github.f000nkkk.livingrealms.foundation.memory;

import java.nio.ByteOrder;

import jdk.incubator.vector.FloatVector;
import jdk.incubator.vector.VectorSpecies;

/**
 * Explicit opt-in accelerator; not on the ordinary mod classpath.
 * No segment escape, no extra payload allocation, and no fused multiply-add.
 */
public final class VectorFloatKernels {

    private static final VectorSpecies<Float> SPECIES = FloatVector.SPECIES_PREFERRED;
    private static final ByteOrder ORDER = ByteOrder.nativeOrder();

    private VectorFloatKernels() {}

    /** Companion-only provider; obtaining it requires the explicitly resolved Vector API. */
    public static FloatKernels provider() {
        return Provider.INSTANCE;
    }

    private enum Provider implements FloatKernels {
        INSTANCE;

        @Override public Mode mode() { return Mode.VECTOR; }

        @Override
        public void add(GenerationalComponentStorage storage, int field, float delta) {
            addFloat(storage, field, delta);
        }

        @Override
        public void addScaled(GenerationalComponentStorage storage, int targetField, int sourceField, float scale) {
            addScaledFloat(storage, targetField, sourceField, scale);
        }
    }

    public static int lanes() {
        return SPECIES.length();
    }

    public static void addFloat(GenerationalComponentStorage storage, int field, float delta) {
        int count = storage.size();
        var target = storage.floatPrefix(field, count);
        int limit = SPECIES.loopBound(count);
        for (int row = 0; row < limit; row += SPECIES.length()) {
            long offset = (long) row * Float.BYTES;
            FloatVector.fromMemorySegment(SPECIES, target, offset, ORDER)
                    .add(delta).intoMemorySegment(target, offset, ORDER);
        }
        DenseFloatOperations.add(target, limit, count, delta);
    }

    public static void addScaledFloat(GenerationalComponentStorage storage, int targetField,
            int sourceField, float scale) {
        int count = storage.size();
        var target = storage.floatPrefix(targetField, count);
        var source = storage.floatPrefix(sourceField, count);
        int limit = SPECIES.loopBound(count);
        for (int row = 0; row < limit; row += SPECIES.length()) {
            long offset = (long) row * Float.BYTES;
            var t = FloatVector.fromMemorySegment(SPECIES, target, offset, ORDER);
            var input = FloatVector.fromMemorySegment(SPECIES, source, offset, ORDER);
            t.add(input.mul(scale)).intoMemorySegment(target, offset, ORDER);
        }
        DenseFloatOperations.addScaled(target, source, limit, count, scale);
    }
}
