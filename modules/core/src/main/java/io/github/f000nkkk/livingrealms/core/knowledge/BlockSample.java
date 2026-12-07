package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.HashSet;
import java.util.function.BiFunction;
import java.util.function.Function;

import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.foundation.memory.IntColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScopeState;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Owner-confined, explicitly captured evidence. No world reference or live block access is retained. */
public final class BlockSample implements AutoCloseable {

    public enum CaptureError {
        VOLUME_EXCEEDED, MEMORY_CAPACITY, BLOCK_UNAVAILABLE, PALETTE_CAPACITY, METADATA_CAPACITY
    }

    public enum RestoreError {
        VOLUME_EXCEEDED, CELL_COUNT, PALETTE_CAPACITY, METADATA_CAPACITY, DUPLICATE_STATE,
        INVALID_INDEX, MEMORY_CAPACITY
    }

    /** Trusted reader: authorized, already-loaded world only. None means unavailable, not air. */
    @FunctionalInterface
    public interface Reader {
        Option<SampleBlockState> read(int x, int y, int z);
    }

    private final SpatialZone source;
    private final MemoryScope scope;
    private final IntColumn cells;
    private List<SampleBlockState> palette;

    private BlockSample(SpatialZone source, MemoryScope scope, IntColumn cells, List<SampleBlockState> palette) {
        this.source = source;
        this.scope = scope;
        this.cells = cells;
        this.palette = List.copyOf(palette);
    }

    /**
     * Capture an already-authorized current zone on the world owner, explicitly.
     * X varies fastest, then Z, then Y. No publication on unavailable blocks or budget refusal.
     * Palette references are bounded by maxPalette; LRMS accounts for primitive cell storage.
     */
    public static Result<BlockSample, CaptureError> capture(SpatialZone source, Reader reader,
            int maxBlocks, int maxPalette, MemoryBudget budget) {
        requireNonNull(source);
        requireNonNull(reader);
        requireNonNull(budget);
        checkLimits(maxBlocks, maxPalette);
        var bounds = source.definition().bounds();
        if (!bounds.fitsVolume(maxBlocks)) {
            return err(CaptureError.VOLUME_EXCEEDED);
        }
        int count = (int) bounds.volume();
        return allocate(count, budget, error -> CaptureError.MEMORY_CAPACITY,
                (scope, cells) -> fill(source, reader, maxPalette, scope, cells));
    }

    /**
     * Restore already decoded evidence without accessing a live world.
     * Caller owns the input arrays/list; no mutable input or column is exposed.
     * All semantic checks precede reservation. Archive callers must bound encoded bytes
     * before materializing input and separately authenticate provenance.
     */
    public static Result<BlockSample, RestoreError> restore(SpatialZone source, List<SampleBlockState> palette,
            int[] indices, int maxBlocks, int maxPalette, MemoryBudget budget) {
        requireNonNull(source);
        requireNonNull(palette);
        requireNonNull(indices);
        requireNonNull(budget);
        checkLimits(maxBlocks, maxPalette);
        var bounds = source.definition().bounds();
        if (!bounds.fitsVolume(maxBlocks)) {
            return err(RestoreError.VOLUME_EXCEEDED);
        }
        if (indices.length != bounds.volume()) {
            return err(RestoreError.CELL_COUNT);
        }
        if (palette.isEmpty() || palette.size() > maxPalette) {
            return err(RestoreError.PALETTE_CAPACITY);
        }
        var unique = new HashSet<SampleBlockState>();
        for (var state : palette) {
            if (!requireNonNull(state).fitsMetadata()) {
                return err(RestoreError.METADATA_CAPACITY);
            }
            if (!unique.add(state)) {
                return err(RestoreError.DUPLICATE_STATE);
            }
        }
        for (int index : indices) {
            if (index < 0 || index >= palette.size()) {
                return err(RestoreError.INVALID_INDEX);
            }
        }
        var immutablePalette = List.copyOf(palette);
        return allocate(indices.length, budget, error -> RestoreError.MEMORY_CAPACITY, (scope, cells) -> {
            for (int i = 0; i < indices.length; i++) {
                cells.set(i, indices[i]);
            }
            return ok(new BlockSample(source, scope, cells, immutablePalette));
        });
    }

    private static void checkLimits(int maxBlocks, int maxPalette) {
        if (maxBlocks <= 0 || maxPalette <= 0) {
            throw new IllegalArgumentException("Invalid trusted sample limits");
        }
    }

    private static <E> Result<BlockSample, E> allocate(int count, MemoryBudget budget,
            Function<MemoryError, E> memoryError, BiFunction<MemoryScope, IntColumn, Result<BlockSample, E>> fill) {
        var scope = new MemoryScope(budget, MemoryBackend.HEAP);
        boolean retained = false;
        try {
            var result = scope.allocateIntArray(count)
                    .mapErr(memoryError)
                    .andThen(cells -> fill.apply(scope, cells));
            retained = result.isOk();
            return result;
        } finally {
            if (!retained) {
                scope.close();
            }
        }
    }

    private static Result<BlockSample, CaptureError> fill(SpatialZone source, Reader reader,
            int maxPalette, MemoryScope scope, IntColumn cells) {
        var palette = new ArrayList<SampleBlockState>();
        var indices = new HashMap<SampleBlockState, Integer>();
        var bounds = source.definition().bounds();
        int index = 0;
        // Widen loop counters so an inclusive Integer.MAX_VALUE endpoint cannot wrap.
        for (long y = bounds.min().y(); y <= bounds.max().y(); y++) {
            for (long z = bounds.min().z(); z <= bounds.max().z(); z++) {
                for (long x = bounds.min().x(); x <= bounds.max().x(); x++) {
                    var value = requireNonNull(reader.read((int) x, (int) y, (int) z));
                    if (!(value instanceof Some<SampleBlockState>(var state))) {
                        return err(CaptureError.BLOCK_UNAVAILABLE);
                    }
                    if (!state.fitsMetadata()) {
                        return err(CaptureError.METADATA_CAPACITY);
                    }
                    var slot = indices.get(state);
                    if (slot == null) {
                        if (palette.size() == maxPalette) {
                            return err(CaptureError.PALETTE_CAPACITY);
                        }
                        slot = palette.size();
                        indices.put(state, slot);
                        palette.add(state);
                    }
                    cells.set(index++, slot);
                }
            }
        }
        return ok(new BlockSample(source, scope, cells, palette));
    }

    /** Immutable provenance, including dimension, geometry and explicit content revision. */
    public SpatialZone source() {
        return source;
    }

    public int blockCount() {
        return cells.length();
    }

    public SampleBlockState stateAt(int index) {
        return palette.get(cells.get(index));
    }

    /** Immutable palette, accessible only while this sample is open on its owner. */
    List<SampleBlockState> palette() {
        checkOpen();
        return palette;
    }

    int paletteIndexAt(int index) {
        return cells.get(index);
    }

    void checkOpen() {
        if (scope.state() != MemoryScopeState.OPEN) {
            throw new IllegalStateException("Block sample is not open");
        }
    }

    @Override
    public void close() {
        scope.close();
        palette = List.of();
    }
}
