package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

/** Small, damped secondary movement of the adult clothed torso contour. */
final class CitizenGarmentMotion {
    private static final float MAX_DEFLECTION = 0.045F;
    private static final double MAX_TICK_DISTANCE_SQUARED = 1;

    private int tick = Integer.MIN_VALUE;
    private double x;
    private double y;
    private double z;
    private float previous;
    private float depth;
    private float velocity;

    float sample(int time, double px, double py, double pz, float partialTick) {
        if (!Double.isFinite(px) || !Double.isFinite(py) || !Double.isFinite(pz)) {
            tick = Integer.MIN_VALUE;
            return 0;
        }
        if (time != tick) {
            double dx = px - x;
            double dy = py - y;
            double dz = pz - z;
            if ((long) time - tick != 1L || dx * dx + dy * dy + dz * dz > MAX_TICK_DISTANCE_SQUARED) {
                previous = depth = velocity = 0;
            } else {
                previous = depth;
                float goal = (float) Math.clamp(0.13 * dy + 0.065 * Math.hypot(dx, dz),
                        -MAX_DEFLECTION, MAX_DEFLECTION);
                velocity = (velocity + (goal - depth) * 0.42F) * 0.61F;
                depth = Math.clamp(depth + velocity, -MAX_DEFLECTION, MAX_DEFLECTION);
                if (goal == 0 && Math.abs(depth) + Math.abs(velocity) < 0.0001F) depth = velocity = 0;
            }
            tick = time;
            x = px;
            y = py;
            z = pz;
        }
        float blend = Float.isFinite(partialTick) ? Math.clamp(partialTick, 0, 1) : 0;
        return previous + (depth - previous) * blend;
    }
}
