package io.github.f000nkkk.livingrealms.core.knowledge;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Owner-confined exact repetition analysis of a captured horizontal construction sample. */
public final class SampleRepeat {

    public enum Axis { X, Z }
    public enum Error { NO_COMPLETE_REPEAT, MEMORY_CAPACITY }

    private SampleRepeat() {}

    /**
     * Return the shortest exact longitudinal period with at least two complete repetitions.
     * Each slice compares all block states across the other horizontal axis and height.
     * No sample ownership transfers, no mutable world access and no persistent derived data.
     * Scratch is one LRMS int per longitudinal slice, released before return.
     */
    public static Result<Integer, Error> period(BlockSample sample, Axis axis, MemoryBudget scratchBudget) {
        requireNonNull(sample).checkOpen();
        requireNonNull(axis);
        requireNonNull(scratchBudget);
        var bounds = sample.source().definition().bounds();
        // An open sample already admits a positive int-sized total volume.
        int width = (int) ((long) bounds.max().x() - bounds.min().x() + 1);
        int depth = (int) ((long) bounds.max().z() - bounds.min().z() + 1);
        int length = axis == Axis.X ? width : depth;
        if (length < 2) {
            return err(Error.NO_COMPLETE_REPEAT);
        }
        int innerWidth = axis == Axis.X ? 1 : width;
        int stride = axis == Axis.X ? width : width * depth;
        try (var scope = new MemoryScope(scratchBudget, MemoryBackend.HEAP)) {
            return scope.allocateIntArray(length).mapErr(error -> Error.MEMORY_CAPACITY)
                    .andThen(prefix -> {
                        prefix.set(0, 0);
                        for (int slice = 1; slice < length; slice++) {
                            int matched = prefix.get(slice - 1);
                            while (true) {
                                if (sameSlice(sample, slice, matched, innerWidth, stride)) {
                                    matched++;
                                    break;
                                }
                                if (matched == 0) {
                                    break;
                                }
                                matched = prefix.get(matched - 1);
                            }
                            prefix.set(slice, matched);
                        }
                        int period = length - prefix.get(length - 1);
                        if (period > length / 2 || length % period != 0) {
                            return err(Error.NO_COMPLETE_REPEAT);
                        }
                        return ok(period);
                    });
        }
    }

    private static boolean sameSlice(BlockSample sample, int a, int b, int innerWidth, int stride) {
        int first = a * innerWidth;
        int second = b * innerWidth;
        int rows = sample.blockCount() / stride;
        for (int row = 0; row < rows; row++) {
            int offset = row * stride;
            for (int cell = 0; cell < innerWidth; cell++) {
                // Both slices belong to the same palette: equal index means equal full block state.
                if (sample.paletteIndexAt(offset + first + cell) != sample.paletteIndexAt(offset + second + cell)) {
                    return false;
                }
            }
        }
        return true;
    }
}
