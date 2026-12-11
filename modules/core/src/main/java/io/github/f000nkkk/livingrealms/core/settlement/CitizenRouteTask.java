package io.github.f000nkkk.livingrealms.core.settlement;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Bounded, immutable progress of a local route; only a committed step advances it. */
public record CitizenRouteTask(BlockPoint expected, BlockPoint goal, int remaining) {

    public static final int MAX_STEPS = 32;

    public enum Failure { ARRIVED, EXHAUSTED, STALE_POSITION, INVALID_STEP }

    public CitizenRouteTask {
        requireNonNull(expected);
        requireNonNull(goal);
        if (remaining < 0 || remaining > MAX_STEPS) {
            throw new IllegalArgumentException("Invalid route step budget");
        }
    }

    public static CitizenRouteTask start(BlockPoint expected, BlockPoint goal) {
        return new CitizenRouteTask(expected, goal, MAX_STEPS);
    }

    public boolean arrived() {
        return expected.equals(goal);
    }

    public boolean exhausted() {
        return remaining == 0;
    }

    public Result<CitizenRouteTask, Failure> advance(BlockPoint from, BlockPoint to) {
        requireNonNull(from);
        requireNonNull(to);
        return advance(from, to, CitizenStepMotion.between(from, to).isOk());
    }

    /** Called with the actual motion only after both native movement and the saved rest commit. */
    public Result<CitizenRouteTask, Failure> advance(CitizenStepMotion motion) {
        requireNonNull(motion);
        return advance(motion.start(), motion.end(), !motion.terrain());
    }

    private Result<CitizenRouteTask, Failure> advance(BlockPoint from, BlockPoint to, boolean valid) {
        if (arrived()) {
            return err(Failure.ARRIVED);
        }
        if (exhausted()) {
            return err(Failure.EXHAUSTED);
        }
        if (!expected.equals(from)) {
            return err(Failure.STALE_POSITION);
        }
        if (!valid) {
            return err(Failure.INVALID_STEP);
        }
        return ok(new CitizenRouteTask(to, goal, remaining - 1));
    }
}
