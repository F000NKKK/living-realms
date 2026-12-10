package io.github.f000nkkk.livingrealms.platform.spatial;

/** Minecraft yaw for one validated cardinal motion sample, without renderer state or an extra clock. */
public final class CitizenStepFacing {
    private static final double MAX_SAMPLE_SPAN = 1;
    private static final double MAX_TURN_PER_SAMPLE = 30;
    private static final double FULL_TURN = 360;

    private CitizenStepFacing() {}

    public static float yaw(float current, double deltaX, double deltaZ) {
        double span = Math.abs(deltaX) + Math.abs(deltaZ);
        if (!Float.isFinite(current) || !(span > 0) || span > MAX_SAMPLE_SPAN) return current;

        // Only normal single-axis horizontal route samples supply a heading.
        if (deltaX != 0 && deltaZ != 0) return current;
        double target = Math.toDegrees(Math.atan2(-deltaX, deltaZ));
        double shortestTurn = Math.IEEEremainder(target - current, FULL_TURN);
        return (float) (current + Math.clamp(shortestTurn, -MAX_TURN_PER_SAMPLE, MAX_TURN_PER_SAMPLE));
    }
}
