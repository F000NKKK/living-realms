package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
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
