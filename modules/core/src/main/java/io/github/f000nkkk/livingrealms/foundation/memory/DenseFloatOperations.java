package io.github.f000nkkk.livingrealms.foundation.memory;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

/** Scalar bulk operations over validated, owner-confined float regions. */
final class DenseFloatOperations {

    private static final ValueLayout.OfFloat FLOAT = ValueLayout.JAVA_FLOAT_UNALIGNED;

    private DenseFloatOperations() {}

    static void add(MemorySegment target, int start, int count, float delta) {
        for (int row = start; row < count; row++) {
            target.setAtIndex(FLOAT, row, target.getAtIndex(FLOAT, row) + delta);
        }
    }

    static void addScaled(MemorySegment target, MemorySegment source, int start, int count, float scale) {
        for (int row = start; row < count; row++) {
            target.setAtIndex(FLOAT, row, target.getAtIndex(FLOAT, row) + source.getAtIndex(FLOAT, row) * scale);
        }
    }

    static double sum(MemorySegment source, int count) {
        double sum = 0;
        for (int row = 0; row < count; row++) {
            sum += source.getAtIndex(FLOAT, row);
        }
        return sum;
    }
}
