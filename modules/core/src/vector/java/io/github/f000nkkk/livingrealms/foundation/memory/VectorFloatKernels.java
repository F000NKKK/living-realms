package io.github.f000nkkk.livingrealms.foundation.memory;

import java.nio.ByteOrder;
import java.lang.foreign.MemorySegment;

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

    private static final class Provider extends FloatKernels {
        private static final Provider INSTANCE = new Provider();

        @Override public Mode mode() { return Mode.VECTOR; }

        @Override
        void addRegion(MemorySegment target, int count, float delta) {
            vectorAdd(target, count, delta);
        }

        @Override
        void addScaledRegion(MemorySegment target, MemorySegment source, int count, float scale) {
            vectorAddScaled(target, source, count, scale);
        }
    }

    public static int lanes() {
        return SPECIES.length();
    }

    public static void addFloat(GenerationalComponentStorage storage, int field, float delta) {
        provider().add(storage, field, delta);
    }

    private static void vectorAdd(MemorySegment target, int count, float delta) {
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
        provider().addScaled(storage, targetField, sourceField, scale);
    }

    private static void vectorAddScaled(MemorySegment target, MemorySegment source, int count, float scale) {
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
