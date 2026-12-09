package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.List;
import java.util.function.Predicate;
import java.util.function.IntPredicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Compact read-only plan in the source dimension and positive source-axis direction.
 * Borrows the profile on its owner; closing that profile invalidates cell reads.
 * No permission, collision, block placement or material admission is implied.
 */
public final class StraightSamplePlan {

    public enum Error { INVALID_LENGTH, VOLUME_EXCEEDED, OUTSIDE_BOUNDS }

    public record Cell(BlockPoint position, SampleBlockState state) {}

    public enum InspectionError { INVALID_START }

    public enum Observation { MATCHING, PLACEMENT, CLEARANCE_CONFLICT, OTHER_MISMATCH, UNAVAILABLE }

    @FunctionalInterface
    interface ObservationSink {
        ObservationSink DISCARD = (index, observation) -> {};
        void accept(int index, Observation observation);
    }

    /**
     * Observations for [start, next). Counts partition that range exactly.
     * Candidates and conflicts are descriptions, never authorization to modify blocks.
     */
    public record Inspection(int start, int next, int matching, int placementCandidates,
            int clearanceConflicts, int otherMismatches, int unavailable) {}

    /** At most one historical example of each actionable mismatch category. */
    public record Markers(Option<BlockPoint> placement, Option<BlockPoint> conflict) {
        public static final Markers EMPTY = new Markers(none(), none());

        public Markers {
            requireNonNull(placement);
            requireNonNull(conflict);
        }

        Markers followedBy(Markers later) {
            return new Markers(placement.orElse(later::placement), conflict.orElse(later::conflict));
        }
    }

    public record InspectionDetail(Inspection observation, Markers markers) {}

    private final RepeatingSampleProfile profile;
    private final Cuboid bounds;
    private final int length;
    private final int cellCount;

    private StraightSamplePlan(RepeatingSampleProfile profile, Cuboid bounds, int length, int cellCount) {
        this.profile = profile;
        this.bounds = bounds;
        this.length = length;
        this.cellCount = cellCount;
    }

    /**
     * Caller supplies trusted allowed bounds and positive maximum cell count.
     * Anchor is the inclusive minimum corner, not a centerline.
     * All dimensions are positive; wide endpoint arithmetic precedes narrowing.
     */
    public static Result<StraightSamplePlan, Error> create(RepeatingSampleProfile profile,
            BlockPoint origin, int length, Cuboid allowed, int maxCells) {
        requireNonNull(profile).checkOpen();
        requireNonNull(origin);
        requireNonNull(allowed);
        if (maxCells <= 0) {
            throw new IllegalArgumentException("Invalid trusted plan volume limit");
        }
        if (length <= 0) {
            return err(Error.INVALID_LENGTH);
        }
        if (length > maxCells / profile.width() / profile.height()) {
            return err(Error.VOLUME_EXCEEDED);
        }
        boolean alongX = profile.axis() == SampleRepeat.Axis.X;
        long maxX = (long) origin.x() + (alongX ? length : profile.width()) - 1;
        long maxY = (long) origin.y() + profile.height() - 1;
        long maxZ = (long) origin.z() + (alongX ? profile.width() : length) - 1;
        if (!allowed.contains(origin) || maxX > allowed.max().x()
                || maxY > allowed.max().y() || maxZ > allowed.max().z()) {
            return err(Error.OUTSIDE_BOUNDS);
        }
        var bounds = new Cuboid(origin, new BlockPoint((int) maxX, (int) maxY, (int) maxZ));
        return ok(new StraightSamplePlan(profile, bounds, length, length * profile.width() * profile.height()));
    }

    public SpatialZone source() {
        return profile.source();
    }

    public Cuboid bounds() {
        return bounds;
    }

    public int cellCount() {
        return cellCount;
    }

    /**
     * Exact desired-state counts in source palette order, including air.
     * Scratch uses one LRMS int per palette entry, released before return.
     * The bounded immutable result survives profile closure. Does not read the
     * destination or resolve block states into inventory items.
     */
    public Result<List<RepeatingSampleProfile.StateCount>, MemoryError> stateCounts(MemoryBudget scratchBudget) {
        return profile.stateCounts(length, requireNonNull(scratchBudget));
    }

    /**
     * Inspect at most maxReads cells on the profile owner. The trusted reader must
     * enforce the source dimension, authorization and loaded-only access. None
     * means unavailable, never air. isAir is a trusted platform capability.
     * Results are observational, not a consistent world snapshot or approval.
     * The caller owns scheduling and must revalidate before any later mutation.
     */
    public Result<Inspection, InspectionError> inspect(int start, int maxReads,
            BlockSample.Reader reader, Predicate<SampleBlockState> isAir) {
        return inspectDetailed(start, maxReads, reader, isAir).map(InspectionDetail::observation);
    }

    /** Same single-pass observation, with two bounded example positions. */
    public Result<InspectionDetail, InspectionError> inspectDetailed(int start, int maxReads,
            BlockSample.Reader reader, Predicate<SampleBlockState> isAir) {
        return inspectDetailed(start, maxReads, reader, isAir, ObservationSink.DISCARD);
    }

    /** Package-private sink receives provisional observations; publish only after success. */
    Result<InspectionDetail, InspectionError> inspectDetailed(int start, int maxReads,
            BlockSample.Reader reader, Predicate<SampleBlockState> isAir, ObservationSink sink) {
        profile.checkOpen();
        requireNonNull(sink);
        requireNonNull(reader);
        requireNonNull(isAir);
        if (maxReads <= 0) {
            throw new IllegalArgumentException("Invalid trusted inspection quota");
        }
        if (start < 0 || start >= cellCount) {
            return err(InspectionError.INVALID_START);
        }
        int next = start + Math.min(maxReads, cellCount - start);
        int matching = 0;
        int placement = 0;
        int clearance = 0;
        int other = 0;
        int unavailable = 0;
        Option<BlockPoint> firstPlacement = none();
        Option<BlockPoint> firstConflict = none();
        for (int index = start; index < next; index++) {
            var cell = cellAt(index);
            var position = cell.position();
            var observed = requireNonNull(reader.read(position.x(), position.y(), position.z()));
            if (!(observed instanceof Some<SampleBlockState>(var actual))) {
                unavailable++;
                sink.accept(index, Observation.UNAVAILABLE);
            } else if (cell.state().equals(actual)) {
                matching++;
                sink.accept(index, Observation.MATCHING);
            } else {
                boolean desiredAir = isAir.test(cell.state());
                boolean actualAir = isAir.test(actual);
                if (!desiredAir && actualAir) {
                    placement++;
                    sink.accept(index, Observation.PLACEMENT);
                    if (firstPlacement.isNone()) {
                        firstPlacement = some(position);
                    }
                } else {
                    if (desiredAir == actualAir) {
                        other++;
                        sink.accept(index, Observation.OTHER_MISMATCH);
                    } else {
                        clearance++;
                        sink.accept(index, Observation.CLEARANCE_CONFLICT);
                    }
                    if (firstConflict.isNone()) {
                        firstConflict = some(position);
                    }
                }
            }
        }
        // A trusted callback must not retire the borrowed profile mid-inspection.
        profile.checkOpen();
        return ok(new InspectionDetail(new Inspection(start, next, matching, placement, clearance, other, unavailable),
                new Markers(firstPlacement, firstConflict)));
    }

    /** Internal selection over this plan's committed inspection prefix. */
    Result<List<RepeatingSampleProfile.StateCount>, MemoryError> selectedStateCounts(
            int committed, IntPredicate include, MemoryBudget scratchBudget) {
        return profile.selectedStateCounts(length, committed, include, scratchBudget);
    }

    void checkOpen() {
        profile.checkOpen();
    }

    /** Longitudinal varies fastest, then transverse, then vertical. No bulk cell list is allocated. */
    public Cell cellAt(int index) {
        if (index < 0 || index >= cellCount) {
            throw new IndexOutOfBoundsException(index);
        }
        int longitudinal = index % length;
        int slice = index / length;
        int transverse = slice % profile.width();
        int vertical = slice / profile.width();
        boolean alongX = profile.axis() == SampleRepeat.Axis.X;
        var origin = bounds.min();
        return new Cell(new BlockPoint(origin.x() + (alongX ? longitudinal : transverse),
                origin.y() + vertical, origin.z() + (alongX ? transverse : longitudinal)),
                profile.stateAt(longitudinal, transverse, vertical));
    }
}
