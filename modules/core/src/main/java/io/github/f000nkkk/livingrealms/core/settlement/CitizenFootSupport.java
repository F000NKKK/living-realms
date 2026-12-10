package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Loaded terrain can supply an exact feet height without changing the saved navigation cell. */
public record CitizenFootSupport(BlockPoint cell, Surface surface) {

    public enum Surface { FULL_BLOCK_BELOW, LOWER_SLAB_IN_CELL }
    public enum Failure { NOT_CARDINAL_NEIGHBORS, HEIGHT_CHANGE_TOO_LARGE }

    public record Feet(double x, double y, double z) {}

    /** An axis-aligned sweep of a translated body; endpoints alone do not prove clearance. */
    public record Sweep(Feet from, Feet to) {}

    public CitizenFootSupport {
        requireNonNull(cell);
        requireNonNull(surface);
    }

    private long heightInHalfBlocks() {
        return 2L * cell.y() + (surface == Surface.LOWER_SLAB_IN_CELL ? 1 : 0);
    }

    public Feet feet() {
        return new Feet(cell.x() + 0.5, heightInHalfBlocks() * 0.5, cell.z() + 0.5);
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
        long rise = target.heightInHalfBlocks() - heightInHalfBlocks();
        if (Math.abs(rise) > 1) {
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
