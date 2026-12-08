package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Owner-confined sequential survey of a borrowed straight plan.
 * Keeps aggregate counters and two example positions; no world references or per-cell storage.
 * The caller must retire this session before closing its profile.
 */
public final class PlanInspectionSession {

    public enum Error { COMPLETE, CANCELLED }

    private final StraightSamplePlan plan;
    private StraightSamplePlan.Inspection progress = new StraightSamplePlan.Inspection(0, 0, 0, 0, 0, 0, 0);
    private StraightSamplePlan.Markers markers = StraightSamplePlan.Markers.EMPTY;
    private boolean cancelled;
    private boolean inspecting;

    public PlanInspectionSession(StraightSamplePlan plan) {
        this.plan = requireNonNull(plan);
        plan.checkOpen();
    }

    /** Immutable cumulative observation; never establishes world consistency or authorization. */
    public StraightSamplePlan.Inspection progress() {
        plan.checkOpen();
        return progress;
    }

    public StraightSamplePlan.Markers markers() {
        plan.checkOpen();
        return markers;
    }

    public boolean isComplete() {
        plan.checkOpen();
        return progress.next() == plan.cellCount();
    }

    /** Cancellation is terminal and does not close the borrowed profile. */
    public void cancel() {
        checkIdle();
        cancelled = true;
    }

    /**
     * Read at most maxReads new cells, committing counters only after a successful batch.
     * Unavailable observations are counted, not retried automatically.
     * The owner supplies current authorized loaded-only access on every step.
     */
    public Result<StraightSamplePlan.Inspection, Error> advance(int maxReads,
            BlockSample.Reader reader, Predicate<SampleBlockState> isAir) {
        return advance(maxReads, reader, isAir, StraightSamplePlan.ObservationSink.DISCARD);
    }

    Result<StraightSamplePlan.Inspection, Error> advance(int maxReads,
            BlockSample.Reader reader, Predicate<SampleBlockState> isAir, StraightSamplePlan.ObservationSink sink) {
        checkIdle();
        requireNonNull(sink);
        requireNonNull(reader);
        requireNonNull(isAir);
        if (maxReads <= 0) {
            throw new IllegalArgumentException("Invalid trusted inspection quota");
        }
        if (cancelled) {
            return err(Error.CANCELLED);
        }
        if (isComplete()) {
            return err(Error.COMPLETE);
        }
        inspecting = true;
        try {
            var detail = plan.inspectDetailed(progress.next(), maxReads, reader, isAir, sink)
                    .unwrapOrElse(error -> { throw new IllegalStateException("Invalid internal inspection cursor"); });
            var batch = detail.observation();
            markers = markers.followedBy(detail.markers());
            progress = new StraightSamplePlan.Inspection(0, batch.next(),
                    progress.matching() + batch.matching(),
                    progress.placementCandidates() + batch.placementCandidates(),
                    progress.clearanceConflicts() + batch.clearanceConflicts(),
                    progress.otherMismatches() + batch.otherMismatches(),
                    progress.unavailable() + batch.unavailable());
            return ok(progress);
        } finally {
            inspecting = false;
        }
    }

    private void checkIdle() {
        plan.checkOpen();
        if (inspecting) {
            throw new IllegalStateException("Reentrant plan inspection");
        }
    }
}
