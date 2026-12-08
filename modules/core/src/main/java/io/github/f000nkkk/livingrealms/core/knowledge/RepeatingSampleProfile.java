package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.foundation.memory.IntColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScopeState;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Owned, owner-confined motif in longitudinal/transverse/vertical coordinates. */
public final class RepeatingSampleProfile implements AutoCloseable {

    private final SpatialZone source;
    private final SampleRepeat.Axis axis;
    private final int period;
    private final int width;
    private final int height;
    private final MemoryScope scope;
    private final IntColumn cells;
    private List<SampleBlockState> palette;

    private RepeatingSampleProfile(BlockSample sample, SampleRepeat.Axis axis, int period,
            int width, int height, MemoryScope scope, IntColumn cells) {
        this.source = sample.source();
        this.axis = axis;
        this.period = period;
        this.width = width;
        this.height = height;
        this.scope = scope;
        this.cells = cells;
        this.palette = sample.palette();
    }

    /**
     * Extract the shortest complete motif. Scratch and motif allocations share the
     * supplied budget but do not overlap. The original sample remains caller-owned.
     * Its bounded immutable palette is shared by reference; no mutable sample is retained.
     */
    public static Result<RepeatingSampleProfile, SampleRepeat.Error> extract(
            BlockSample sample, SampleRepeat.Axis axis, MemoryBudget budget) {
        return SampleRepeat.period(sample, axis, budget)
                .andThen(period -> copy(sample, axis, period, budget));
    }

    private static Result<RepeatingSampleProfile, SampleRepeat.Error> copy(
            BlockSample sample, SampleRepeat.Axis axis, int period, MemoryBudget budget) {
        var bounds = sample.source().definition().bounds();
        int xSize = (int) ((long) bounds.max().x() - bounds.min().x() + 1);
        int zSize = (int) ((long) bounds.max().z() - bounds.min().z() + 1);
        int height = (int) ((long) bounds.max().y() - bounds.min().y() + 1);
        boolean alongX = axis == SampleRepeat.Axis.X;
        int width = alongX ? zSize : xSize;
        // The motif is a subset of the admitted int-sized source volume.
        int count = period * width * height;
        var scope = new MemoryScope(budget, MemoryBackend.HEAP);
        boolean retained = false;
        try {
            var result = scope.allocateIntArray(count)
                    .mapErr(error -> SampleRepeat.Error.MEMORY_CAPACITY)
                    .andThen(cells -> {
                        int target = 0;
                        for (int y = 0; y < height; y++) {
                            for (int t = 0; t < width; t++) {
                                for (int l = 0; l < period; l++) {
                                    int x = alongX ? l : t;
                                    int z = alongX ? t : l;
                                    cells.set(target++, sample.paletteIndexAt((y * zSize + z) * xSize + x));
                                }
                            }
                        }
                        return ok(new RepeatingSampleProfile(sample, axis, period, width, height, scope, cells));
                    });
            retained = result.isOk();
            return result;
        } finally {
            if (!retained) {
                scope.close();
            }
        }
    }

    public SpatialZone source() {
        return source;
    }

    public SampleRepeat.Axis axis() {
        return axis;
    }

    public int period() {
        return period;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /**
     * Repeat in the positive longitudinal direction, without rotating block properties.
     * Coordinates are relative to the motif, not world coordinates. Trusted callers
     * must validate target geometry and permissions separately.
     */
    public SampleBlockState stateAt(int longitudinal, int transverse, int vertical) {
        checkOpen();
        if (longitudinal < 0 || transverse < 0 || transverse >= width || vertical < 0 || vertical >= height) {
            throw new IndexOutOfBoundsException("Invalid relative profile coordinates");
        }
        int index = (vertical * width + transverse) * period + longitudinal % period;
        return palette.get(cells.get(index));
    }

    void checkOpen() {
        if (scope.state() != MemoryScopeState.OPEN) {
            throw new IllegalStateException("Profile is closed");
        }
    }

    @Override
    public void close() {
        scope.close();
        palette = List.of();
    }
}
