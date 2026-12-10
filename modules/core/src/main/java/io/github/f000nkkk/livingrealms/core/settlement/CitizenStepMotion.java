package io.github.f000nkkk.livingrealms.core.settlement;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Immutable horizontal single-cell motion geometry. A server owner must recheck
 * the swept collision volume and logical authority before each sample is published.
 * This geometry itself does not mutate ECS or own a native entity.
 */
public final class CitizenStepMotion {

    public static final int TICKS = 8;

    public enum Failure { INVALID_STEP, INVALID_TICK }

    public record Sample(double x, double y, double z, boolean arrived) {}

    private final BlockPoint start;
    private final BlockPoint end;

    private CitizenStepMotion(BlockPoint start, BlockPoint end) {
        this.start = start;
        this.end = end;
    }

    public static Result<CitizenStepMotion, Failure> between(BlockPoint start, BlockPoint end) {
        requireNonNull(start);
        requireNonNull(end);
        if (start.y() != end.y()
                || Math.abs((long) end.x() - start.x()) + Math.abs((long) end.z() - start.z()) != 1) {
            return err(Failure.INVALID_STEP);
        }
        return ok(new CitizenStepMotion(start, end));
    }

    public BlockPoint start() {
        return start;
    }

    public BlockPoint end() {
        return end;
    }

    /** Absolute samples avoid accumulation drift; endpoints are exact block centers. */
    public Result<Sample, Failure> sample(int tick) {
        if (tick < 0 || tick > TICKS) {
            return err(Failure.INVALID_TICK);
        }
        double t = (double) tick / TICKS;
        return ok(new Sample(start.x() + 0.5 + ((long) end.x() - start.x()) * t,
                start.y(), start.z() + 0.5 + ((long) end.z() - start.z()) * t, tick == TICKS));
    }
}
