package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Loaded terrain can supply an exact feet height without changing the saved navigation cell. */
public record CitizenFootSupport(BlockPoint cell, BlockPoint support, double offset) {

    public enum Failure { NOT_CARDINAL_NEIGHBORS, HEIGHT_CHANGE_TOO_LARGE }

    public record Feet(double x, double y, double z) {
        /** Published motion and rest samples are absolute; a matching block alone is not enough. */
        public boolean matches(double px, double py, double pz) {
            return x == px && y == py && z == pz;
        }
    }

    /** Coordinates of the ordinary flat rest pose written by the current archive. */
    public static Feet flatRest(BlockPoint cell) {
        requireNonNull(cell);
        return new Feet(cell.x() + 0.5, cell.y(), cell.z() + 0.5);
    }

    /** An axis-aligned sweep of a translated body; endpoints alone do not prove clearance. */
    public record Sweep(Feet from, Feet to) {}

    public CitizenFootSupport {
        requireNonNull(cell);
        requireNonNull(support);
        long dy = (long) cell.y() - support.y();
        if (support.x() != cell.x() || support.z() != cell.z() || dy < 0 || dy > 1
                || !Double.isFinite(offset) || offset < 0 || offset >= 1) {
            throw new IllegalArgumentException("Invalid measured foot support");
        }
    }

    public Feet feet() {
        return new Feet(cell.x() + 0.5, cell.y() + offset, cell.z() + 0.5);
    }

    /**
     * Conservative clearance envelope only, not a gait or permission to move. A future adapter
     * must check live collision, authority, support and chunk availability before using either
     * direction. Reverse traversal sweeps the same volumes for pre-commit rollback.
     */
    public Result<List<Sweep>, Failure> clearanceTo(CitizenFootSupport target) {
        requireNonNull(target);
        if (Math.abs((long) target.cell.x() - cell.x()) + Math.abs((long) target.cell.z() - cell.z()) != 1) {
            return err(Failure.NOT_CARDINAL_NEIGHBORS);
        }
        double rise = ((long) target.cell.y() - cell.y()) + target.offset - offset;
        if (Math.abs(rise) > 0.5) {
            return err(Failure.HEIGHT_CHANGE_TOO_LARGE);
        }
        var from = feet();
        var to = target.feet();
        if (rise > 0) {
            var raised = new Feet(from.x(), to.y(), from.z());
            return ok(List.of(new Sweep(from, raised), new Sweep(raised, to)));
        }
        if (rise < 0) {
            var raised = new Feet(to.x(), from.y(), to.z());
            return ok(List.of(new Sweep(from, raised), new Sweep(raised, to)));
        }
        return ok(List.of(new Sweep(from, to)));
    }

    /**
     * Check both directions before reporting a read-only rehearsal as clear.
     * Physical rollback is not authorized by this snapshot; it must revalidate.
     */
    public static boolean canRehearse(CitizenFootSupport source, CitizenFootSupport target,
            Predicate<Sweep> clearance) {
        requireNonNull(target);
        requireNonNull(clearance);
        return source.clearanceTo(target).isOkAnd(sweeps -> sweeps.stream().allMatch(clearance))
                && target.clearanceTo(source).isOkAnd(sweeps -> sweeps.stream().allMatch(clearance));
    }
}
