package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import io.github.f000nkkk.livingrealms.platform.render.CitizenIdleGaze;

/** Bounded, fixed-tick inertia for the two long hair locks. */
final class LongHairMotion {
    private static final double FADE_START_SQ = 18 * 18;
    static final double SAMPLE_LIMIT_SQ = 24 * 24;

    record Pose(float pitch, float roll) {
        static final Pose REST = new Pose(0, 0);

        Pose atDistanceSq(double distanceSq) {
            if (distanceSq <= FADE_START_SQ) return this;
            if (!(distanceSq < SAMPLE_LIMIT_SQ) || (pitch == 0 && roll == 0)) return REST;
            float t = (float) ((SAMPLE_LIMIT_SQ - distanceSq) / (SAMPLE_LIMIT_SQ - FADE_START_SQ));
            float weight = t * t * (3 - 2 * t);
            return new Pose(pitch * weight, roll * weight);
        }
    }

    /** Add the same visual head gesture to the inertia input at whole-tick
     * boundaries. Render subframes must not introduce their own yaw velocity. */
    static float headingWithIdleGaze(int tick, int identity, float heading, float bodyHeading,
            float walkStrength, double cameraDistanceSq) {
        float relative = (float) Math.IEEEremainder((double) heading - bodyHeading, 360);
        return heading + CitizenIdleGaze.yaw(tick, 0, identity, walkStrength, relative, cameraDistanceSq);
    }

    private int tick = Integer.MIN_VALUE;
    private double x, y, z;
    private float heading;
    private float pitch, roll, pitchSpeed, rollSpeed, previousPitch, previousRoll;

    Pose sample(int time, double px, double py, double pz, float yaw, float partialTick) {
        if (!Double.isFinite(px) || !Double.isFinite(py) || !Double.isFinite(pz) || !Float.isFinite(yaw)) {
            tick = Integer.MIN_VALUE;
            return Pose.REST;
        }
        if (time != tick) {
            double dx = px - x, dy = py - y, dz = pz - z;
            if ((long) time - tick != 1L || dx * dx + dy * dy + dz * dz > 1) {
                pitch = roll = pitchSpeed = rollSpeed = previousPitch = previousRoll = 0;
            } else {
                previousPitch = pitch;
                previousRoll = roll;
                double radians = Math.toRadians(yaw);
                double sin = Math.sin(radians), cos = Math.cos(radians);
                double forward = -sin * dx + cos * dz;
                double lateral = cos * dx + sin * dz;
                float goalPitch = clamp((float) (0.32 * forward + 0.13 * dy), -0.035F, 0.12F);
                double turn = Math.IEEEremainder((double) yaw - heading, 360);
                float goalRoll = clamp((float) (-0.38 * lateral - 0.003 * turn), -0.075F, 0.075F);
                pitchSpeed = (pitchSpeed + (goalPitch - pitch) * 0.35F) * 0.64F;
                rollSpeed = (rollSpeed + (goalRoll - roll) * 0.35F) * 0.64F;
                pitch = clamp(pitch + pitchSpeed, -0.035F, 0.12F);
                roll = clamp(roll + rollSpeed, -0.075F, 0.075F);
                if (goalPitch == 0 && Math.abs(pitch) + Math.abs(pitchSpeed) < 0.0001F) pitch = pitchSpeed = 0;
                if (goalRoll == 0 && Math.abs(roll) + Math.abs(rollSpeed) < 0.0001F) roll = rollSpeed = 0;
            }
            tick = time;
            x = px;
            y = py;
            z = pz;
            heading = yaw;
        }
        float blend = Float.isFinite(partialTick) ? clamp(partialTick, 0, 1) : 0;
        return new Pose(previousPitch + (pitch - previousPitch) * blend,
                previousRoll + (roll - previousRoll) * blend);
    }

    private static float clamp(float value, float lo, float hi) {
        return Math.max(lo, Math.min(hi, value));
    }
}
