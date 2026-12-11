package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.knowledge.BlockSample;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Server-owner admission for explicit, synchronous sample capture.
 * Share one instance across authenticated requests and reset once per tick.
 * No pending requests, world references or successful sample ownership are retained here.
 */
public final class SampleCaptureGate {

    public sealed interface Failure permits AdmissionError, CaptureFailure {}

    public enum AdmissionError implements Failure {
        NOT_FOUND, STALE_REVISION, VOLUME_EXCEEDED, TICK_CAPACITY, SOURCE_CHANGED
    }

    public record CaptureFailure(BlockSample.CaptureError cause) implements Failure {
        public CaptureFailure {
            requireNonNull(cause);
        }
    }

    private final Thread owner = Thread.currentThread();
    private final MemoryBudget budget;
    private final int maxBlocksPerCapture;
    private final int maxBlocksPerTick;
    private final int maxPalette;
    private int remaining;
    private boolean capturing;

    public SampleCaptureGate(MemoryBudget budget, int maxBlocksPerCapture, int maxBlocksPerTick, int maxPalette) {
        this.budget = requireNonNull(budget);
        if (maxBlocksPerCapture <= 0 || maxBlocksPerTick < maxBlocksPerCapture || maxPalette <= 0) {
            throw new IllegalArgumentException("Invalid trusted capture limits");
        }
        this.maxBlocksPerCapture = maxBlocksPerCapture;
        this.maxBlocksPerTick = maxBlocksPerTick;
        this.maxPalette = maxPalette;
        remaining = maxBlocksPerTick;
    }

    public void nextTick() {
        checkIdle();
        remaining = maxBlocksPerTick;
    }

    /**
     * Caller binds access and reader to the same authenticated player/current dimension
     * and consumes the existing UI action ticket before entry. The reader must not load chunks.
     * Successful return transfers sample ownership to the caller; all failure paths retain none.
     * Admitted attempts charge their entire volume even if reading fails early.
     */
    public Result<BlockSample, Failure> capture(PlayerZoneAccess access, RealmZoneTargets.Target expected,
            Predicate<SpatialZone> visible, BlockSample.Reader reader) {
        checkIdle();
        requireNonNull(access);
        requireNonNull(expected);
        requireNonNull(visible);
        requireNonNull(reader);
        capturing = true;
        try {
            return captureAuthorized(access, expected, visible, reader);
        } finally {
            capturing = false;
        }
    }

    private Result<BlockSample, Failure> captureAuthorized(PlayerZoneAccess access, RealmZoneTargets.Target expected,
            Predicate<SpatialZone> visible, BlockSample.Reader reader) {
        var current = access.inspect(expected.id())
                .filter(zone -> zone.definition().dimension().equals(expected.dimension()))
                .filter(visible);
        if (!(current instanceof Some<SpatialZone>(var source))) {
            return err(AdmissionError.NOT_FOUND);
        }
        if (!source.revision().equals(expected.revision())) {
            return err(AdmissionError.STALE_REVISION);
        }
        var bounds = source.definition().bounds();
        if (!bounds.fitsVolume(maxBlocksPerCapture)) {
            return err(AdmissionError.VOLUME_EXCEEDED);
        }
        int count = (int) bounds.volume();
        if (count > remaining) {
            return err(AdmissionError.TICK_CAPACITY);
        }
        remaining -= count;
        return BlockSample.capture(source, reader, maxBlocksPerCapture, maxPalette, budget)
                .<Failure>mapErr(CaptureFailure::new)
                .andThen(sample -> validatePublication(access, visible, sample));
    }

    private static Result<BlockSample, Failure> validatePublication(PlayerZoneAccess access,
            Predicate<SpatialZone> visible, BlockSample sample) {
        boolean retained = false;
        try {
            var source = sample.source();
            if (!access.inspect(source.id()).filter(visible).isSomeAnd(source::equals)) {
                return err(AdmissionError.SOURCE_CHANGED);
            }
            Result<BlockSample, Failure> outcome = ok(sample);
            retained = true;
            return outcome;
        } finally {
            if (!retained) {
                sample.close();
            }
        }
    }

    private void checkIdle() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Sample capture belongs to another thread");
        }
        if (capturing) {
            throw new IllegalStateException("Sample capture cannot reenter its admission gate");
        }
    }
}
