package io.github.f000nkkk.livingrealms.core.settlement;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition.Rest;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Immutable single-cell motion geometry. A server owner must recheck
 * the swept collision volume and logical authority before each sample is published.
 * This geometry itself does not mutate ECS or own a native entity.
 */
public final class CitizenStepMotion {

    // Five integral server ticks per block: 4 blocks/s at 20 TPS, formerly 2.5.
    public static final int TICKS = 5;
    public static final int TERRAIN_TICKS = 16;

    public enum Failure { INVALID_STEP, INVALID_TICK }

    public record Sample(double x, double y, double z, boolean arrived) {}

    private final Rest start;
    private final Rest end;
    private enum Kind { FLAT, TERRAIN, SCAFFOLD }
    private final Kind kind;

    private CitizenStepMotion(Rest start, Rest end, Kind kind) {
        this.start = start;
        this.end = end;
        this.kind = kind;
    }

    public static Result<CitizenStepMotion, Failure> between(BlockPoint start, BlockPoint end) {
        requireNonNull(start);
        requireNonNull(end);
        if (start.y() != end.y() || !adjacent(start, end)) return err(Failure.INVALID_STEP);
        return ok(new CitizenStepMotion(new Rest(start, 0), new Rest(end, 0), Kind.FLAT));
    }

    /** Explicit walking step. Larger rises require a separate climbing policy. */
    public static Result<CitizenStepMotion, Failure> onTerrain(Rest start, Rest end) {
        requireNonNull(start);
        requireNonNull(end);
        if (!adjacent(start.point(), end.point()) || Math.abs(end.feet().y() - start.feet().y()) > 0.5) {
            return err(Failure.INVALID_STEP);
        }
        return ok(new CitizenStepMotion(start, end, Kind.TERRAIN));
    }

    /** One directed rung, validated natively before movement and on every tick. */
    public static Result<CitizenStepMotion, Failure> onScaffold(Rest start, Rest end) {
        requireNonNull(start);
        requireNonNull(end);
        var from = start.point();
        var to = end.point();
        if (start.offset() != 0 || end.offset() != 0 || from.x() != to.x() || from.z() != to.z()
                || Math.abs((long) to.y() - from.y()) != 1) return err(Failure.INVALID_STEP);
        return ok(new CitizenStepMotion(start, end, Kind.SCAFFOLD));
    }

    private static boolean adjacent(BlockPoint start, BlockPoint end) {
        return Math.abs((long) end.x() - start.x()) + Math.abs((long) end.z() - start.z()) == 1;
    }

    public BlockPoint start() {
        return start.point();
    }

    public BlockPoint end() {
        return end.point();
    }

    public Rest startRest() {
        return start;
    }

    public Rest endRest() {
        return end;
    }

    public boolean terrain() {
        return kind == Kind.TERRAIN;
    }

    public boolean scaffold() {
        return kind == Kind.SCAFFOLD;
    }

    /** Absolute samples avoid drift; land on the exact measured resting height. */
    public Result<Sample, Failure> sample(int tick) {
        int duration = kind == Kind.FLAT ? TICKS : TERRAIN_TICKS;
        if (tick < 0 || tick > duration) return err(Failure.INVALID_TICK);
        double t = (double) tick / duration;
        var from = start.feet();
        var to = end.feet();
        double rise = to.y() - from.y();
        double across = t;
        double vertical = t;
        // Match the conservative body clearance phases. Ascend before crossing
        // the riser; on the way down, clear the edge before lowering the body.
        if (kind == Kind.TERRAIN && rise > 0) {
            across = Math.max(0, 2 * t - 1);
            vertical = Math.min(1, 2 * t);
        } else if (kind == Kind.TERRAIN && rise < 0) {
            across = Math.min(1, 2 * t);
            vertical = Math.max(0, 2 * t - 1);
        }
        return ok(new Sample(from.x() + (to.x() - from.x()) * across,
                from.y() + rise * vertical, from.z() + (to.z() - from.z()) * across, tick == duration));
    }
}
