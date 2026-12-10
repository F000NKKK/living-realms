package io.github.f000nkkk.livingrealms.platform.render;

/** A small client-only yaw offset for stationary citizens with no stronger authored head turn. */
public final class CitizenIdleGaze {
    static final int MIN_PERIOD = 108;
    private static final int PERIOD_VARIANTS = 61;
    static final int TURN_TICKS = 14;
    static final int HOLD_TICKS = 12;
    static final int GESTURE_TICKS = 2 * TURN_TICKS + HOLD_TICKS;
    private static final float MAX_WALK_SPEED = 0.12F;
    private static final float MAX_AUTHORED_YAW = 18F;
    private static final double FADE_START_SQ = 12 * 12;
    private static final double FADE_END_SQ = 16 * 16;
    private static final int PHASE_MIX = 0x9E3779B9;

    private CitizenIdleGaze() {}

    public static float yaw(int tick, float partialTick, int identityHash,
            float walkSpeed, float authoredYaw, double cameraDistanceSq) {
        if (tick < 0 || !Float.isFinite(partialTick) || !Float.isFinite(walkSpeed)
                || !Float.isFinite(authoredYaw) || !Double.isFinite(cameraDistanceSq)
                || cameraDistanceSq < 0 || cameraDistanceSq >= FADE_END_SQ) return 0;
        float idle = 1 - unit(Math.abs(walkSpeed) / MAX_WALK_SPEED);
        float authored = 1 - unit(Math.abs(authoredYaw) / MAX_AUTHORED_YAW);
        if (idle == 0 || authored == 0) return 0;
        float distance = 1 - unit((float) ((cameraDistanceSq - FADE_START_SQ) / (FADE_END_SQ - FADE_START_SQ)));
        int seed = Integer.rotateRight(identityHash * PHASE_MIX, 13);
        int period = MIN_PERIOD + Math.floorMod(identityHash, PERIOD_VARIANTS);
        long clock = (long) tick + Math.floorMod(seed, period);
        float elapsed = clock % period + unit(partialTick);
        if (elapsed >= GESTURE_TICKS) return 0;
        float ramp = elapsed < TURN_TICKS
                ? elapsed / TURN_TICKS
                : unit((GESTURE_TICKS - elapsed) / TURN_TICKS);
        float smooth = ramp * ramp * (3 - 2 * ramp);
        float angle = 9 + Math.floorMod(seed, 6);
        if (((clock / period + seed) & 1) != 0) angle = -angle;
        return angle * smooth * idle * authored * distance;
    }

    private static float unit(float value) {
        return Math.clamp(value, 0, 1);
    }
}
