package io.github.f000nkkk.livingrealms.platform.render;

/** A small client-side knee bend on the forward swing of vanilla's walk cycle. */
public final class CitizenKneeMotion {
    public static final int JOINT_Y = 6;
    static final float WALK_PHASE = 0.6662F;
    static final float MAX_BEND = (float) Math.toRadians(12);
    private static final float MOTION_FLOOR = 0.03F;
    private static final float WALK_STRENGTH = 0.50F;

    private CitizenKneeMotion() {}

    public static float angle(float walkPosition, float walkSpeed, boolean left) {
        if (!Float.isFinite(walkPosition) || !Float.isFinite(walkSpeed) || walkSpeed <= MOTION_FLOOR) return 0;
        // The leg moves forward as the cosine of its hip angle decreases.
        double swing = Math.sin(walkPosition * WALK_PHASE) * (left ? -1 : 1);
        if (swing <= 0) return 0;
        float speed = Math.clamp((walkSpeed - MOTION_FLOOR) / (WALK_STRENGTH - MOTION_FLOOR), 0, 1);
        return (float) (MAX_BEND * swing * swing * speed);
    }

    /** At zero bend, the two halves reproduce the original deformed vertical span. */
    public static float segmentGrow(float grow) {
        return grow * 0.5F;
    }
}
