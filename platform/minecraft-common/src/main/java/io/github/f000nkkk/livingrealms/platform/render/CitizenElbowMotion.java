package io.github.f000nkkk.livingrealms.platform.render;

/** A small forward elbow fold, following the phase of the unmodified shoulder swing. */
public final class CitizenElbowMotion {
    static final float MAX_BEND = (float) Math.toRadians(9);
    private static final float MOTION_FLOOR = 0.03F;
    private static final float WALK_STRENGTH = 0.50F;

    private CitizenElbowMotion() {}

    public static float angle(float walkPosition, float walkSpeed, boolean left) {
        if (!Float.isFinite(walkPosition) || !Float.isFinite(walkSpeed) || walkSpeed <= MOTION_FLOOR) return 0;
        double forward = Math.cos(walkPosition * CitizenKneeMotion.WALK_PHASE) * (left ? -1 : 1);
        if (forward <= 0) return 0;
        float speed = Math.clamp((walkSpeed - MOTION_FLOOR) / (WALK_STRENGTH - MOTION_FLOOR), 0, 1);
        return (float) (-MAX_BEND * forward * forward * speed);
    }
}
