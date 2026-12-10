package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport.Feet;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport.Sweep;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Read-only admission: a translated body envelope and grasp targets, never a movement command. */
public final class CitizenAscentRehearsal {

    // Provisional proportions. Use the realized standing collision box, not the age category.
    private static final double STEP_HEIGHT_PER_BODY = 1.0 / 3;
    private static final double REACH_HEIGHT_PER_BODY = 0.70;
    private static final double MAX_CLIMB_RISE = 1;
    private static final double EDGE_GAP = 1.0 / 32;
    private static final double HAND_SPREAD_PER_WIDTH = 0.32;
    private static final double HAND_HALF_WIDTH = 1.0 / 32;

    public enum Mode { STEP, CLIMB }

    /** Inward grasp points on a shared ledge, one for each arm. */
    public record Grasp(Feet left, Feet right, double halfWidth) {}

    public record Plan(Mode mode, List<Sweep> sweeps, Option<Grasp> grasp) {
        public Plan {
            requireNonNull(mode);
            sweeps = List.copyOf(sweeps);
            requireNonNull(grasp);
        }

        /** Reverse the same phases for rollback clearance, not for admitting a forward descent. */
        public boolean clears(Predicate<Sweep> body, Predicate<Grasp> ledge) {
            requireNonNull(body);
            requireNonNull(ledge);
            if (mode == Mode.CLIMB && !grasp.isSomeAnd(ledge)) return false;
            for (var sweep : sweeps) {
                if (!body.test(sweep)) return false;
            }
            for (int i = sweeps.size() - 1; i >= 0; i--) {
                var sweep = sweeps.get(i);
                if (!body.test(new Sweep(sweep.to(), sweep.from()))) return false;
            }
            return true;
        }
    }

    private CitizenAscentRehearsal() {}

    public static Option<Plan> plan(CitizenFootSupport source, CitizenFootSupport target,
            double bodyHeight, double bodyWidth, double bodyDepth) {
        requireNonNull(source);
        requireNonNull(target);
        if (!(bodyHeight > 0 && bodyHeight <= 2 && bodyWidth > 0 && bodyWidth <= 1
                && bodyDepth > 0 && bodyDepth <= 1)) return none();
        long dx = (long) target.cell().x() - source.cell().x(), dz = (long) target.cell().z() - source.cell().z();
        if (Math.abs(dx) + Math.abs(dz) != 1) return none();
        double rise = target.feet().y() - source.feet().y();
        if (Math.abs(rise) <= bodyHeight * STEP_HEIGHT_PER_BODY && Math.abs(rise) <= 0.5) {
            return source.clearanceTo(target).ok().map(sweeps -> new Plan(Mode.STEP, sweeps, none()));
        }
        // A drop above stepping height is not a climb in reverse.
        if (rise <= 0 || rise > Math.min(MAX_CLIMB_RISE, bodyHeight * REACH_HEIGHT_PER_BODY)) return none();
        var from = source.feet();
        var to = target.feet();
        double halfAlong = (dx == 0 ? bodyDepth : bodyWidth) / 2;
        double approachDistance = 0.5 - halfAlong - EDGE_GAP;
        if (approachDistance <= 0) return none();
        double across = (dx == 0 ? bodyWidth : bodyDepth) * HAND_SPREAD_PER_WIDTH;
        var approach = new Feet(from.x() + dx * approachDistance, from.y(), from.z() + dz * approachDistance);
        var raised = new Feet(approach.x(), to.y(), approach.z());
        double graspX = from.x() + dx * (0.5 + HAND_HALF_WIDTH);
        double graspZ = from.z() + dz * (0.5 + HAND_HALF_WIDTH);
        var grasp = new Grasp(new Feet(graspX + dz * across, to.y(), graspZ - dx * across),
                new Feet(graspX - dz * across, to.y(), graspZ + dx * across), HAND_HALF_WIDTH);
        return some(new Plan(Mode.CLIMB, List.of(new Sweep(from, approach), new Sweep(approach, raised),
                new Sweep(raised, to)), some(grasp)));
    }
}
