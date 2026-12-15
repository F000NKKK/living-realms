package io.github.f000nkkk.livingrealms.platform.render;

/** A client-only stride clock driven by ground distance, not time or render rate. */
public final class CitizenGait {
    /** One full left/right cycle in the units expected by the humanoid model. */
    private static final double PERIOD = Math.TAU / CitizenKneeMotion.WALK_PHASE;
    static final double STRIDE_MULTIPLIER = 1.75;
    static final double ADULT_STRIDE_BLOCKS = 1.24 * STRIDE_MULTIPLIER;
    private static final double MOVEMENT_FLOOR = 0.006;
    private static final double MAX_TICK_DISTANCE = 0.85;
    // Wider hip swing accompanies the longer ground-distance cycle.
    private static final float MAX_STRENGTH = 0.735F;
    private static final float STRENGTH_PER_BLOCK_PER_TICK = 4.0F;
    private static final float EASE_PER_TICK = 0.15F;

    private final double initialPhase;

    private boolean attached;
    private int tick;
    private double x;
    private double z;
    private double startPhase;
    private double advance;
    private float startStrength;
    private float strength;

    public record Pose(float position, float strength) {}

    public CitizenGait() {
        this(0);
    }

    /** An identity phase spreads footfalls without changing stride distance or speed. */
    public CitizenGait(int identityHash) {
        long phase = Integer.toUnsignedLong(Integer.rotateLeft(identityHash * 0x9E3779B9, 13));
        initialPhase = phase * (PERIOD / 0x1.0p32);
    }

    /** Eligibility for a read-only full-block support probe; not a positive grounded result. */
    public static boolean canSampleFlatProjectionSupport(boolean noAi, boolean noGravity, double feetY) {
        return noAi && noGravity && Double.isFinite(feetY) && Math.abs(feetY - Math.rint(feetY)) <= 1e-4;
    }

    /** Observe the current simulation tick position. Further renders of the same
     * tick only interpolate the existing interval; they cannot add distance. */
    public Pose sample(int tick, double x, double z, boolean grounded, float legScale, float partialTick) {
        if (!grounded || !Double.isFinite(x) || !Double.isFinite(z)
                || !Float.isFinite(legScale) || legScale <= 0) {
            attached = false;
            return new Pose(0, 0);
        }
        if (!attached || (tick != this.tick && (long) tick - this.tick != 1L)) {
            restart(tick, x, z);
        } else if (tick != this.tick) {
            double distance = Math.hypot(x - this.x, z - this.z);
            if (distance > MAX_TICK_DISTANCE) {
                restart(tick, x, z);
            } else {
                this.tick = tick;
                this.x = x;
                this.z = z;
                startPhase = wrap(startPhase + advance);
                startStrength = strength;
                boolean moving = distance >= MOVEMENT_FLOOR;
                double cycle = ADULT_STRIDE_BLOCKS * Math.clamp(legScale, 0.35F, 2F);
                advance = moving ? distance / cycle * PERIOD : 0;
                float goal = moving ? Math.min(MAX_STRENGTH, (float) distance * STRENGTH_PER_BLOCK_PER_TICK) : 0;
                strength += Math.clamp(goal - strength, -EASE_PER_TICK, EASE_PER_TICK);
            }
        }
        float blend = Float.isFinite(partialTick) ? Math.clamp(partialTick, 0F, 1F) : 0F;
        return new Pose((float) wrap(startPhase + advance * blend),
                startStrength + (strength - startStrength) * blend);
    }

    private void restart(int tick, double x, double z) {
        attached = true;
        this.tick = tick;
        this.x = x;
        this.z = z;
        startPhase = initialPhase;
        advance = 0;
        startStrength = strength = 0;
    }

    private static double wrap(double phase) {
        return phase % PERIOD;
    }
}
