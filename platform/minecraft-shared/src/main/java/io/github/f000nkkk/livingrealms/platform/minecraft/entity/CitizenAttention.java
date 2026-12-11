package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

/** Transient presentation cue replicated as one value; does not move the logical citizen. */
public record CitizenAttention(boolean hit, float yaw, float pitch, float look, float recoil) {
    private static final long PRESENT = Long.MIN_VALUE;
    private static final long HIT = 1L << 62;
    private static final int HIT_TICKS = 10;
    private static final int SOUND_TICKS = 22;
    private static final int ANGLE_SCALE = 128;

    static long encode(long tick, boolean hit, float yaw, float pitch) {
        long azimuth = Math.round(wrap(yaw) * ANGLE_SCALE) & 0xffffL;
        long elevation = Math.round(Math.clamp(pitch, -90F, 90F)) & 0xffL;
        return PRESENT | (hit ? HIT : 0L) | elevation << 48 | azimuth << 32
                | Integer.toUnsignedLong((int) tick);
    }

    static boolean active(long cue, long tick) {
        if ((cue & PRESENT) == 0) return false;
        int age = (int) tick - (int) cue;
        return age >= 0 && age < ((cue & HIT) != 0 ? HIT_TICKS : SOUND_TICKS);
    }

    static boolean hitActive(long cue, long tick) {
        return (cue & HIT) != 0 && active(cue, tick);
    }

    static CitizenAttention sample(long cue, long tick, float partialTick) {
        if (!active(cue, tick)) return null;
        float age = (int) tick - (int) cue + Math.clamp(partialTick, 0F, 1F);
        boolean hit = (cue & HIT) != 0;
        int duration = hit ? HIT_TICKS : SOUND_TICKS;
        float look = smooth(age / 3F) * smooth((duration - age) / 8F);
        // A fast contact, then a soft recovery. The physical collision and
        // route stay in their authoritative positions.
        float recoil = hit ? smooth(age / 1.5F) * smooth((HIT_TICKS - age) / 8.5F) : 0;
        return new CitizenAttention(hit, (short) (cue >>> 32) / (float) ANGLE_SCALE,
                (byte) (cue >>> 48), look, recoil);
    }

    public float relativeYaw(float bodyYaw) {
        return Math.clamp(wrap(yaw - bodyYaw), -68F, 68F);
    }

    public float relativePitch() {
        return Math.clamp(pitch, -32F, 32F);
    }

    private static float smooth(float value) {
        float t = Math.clamp(value, 0F, 1F);
        return t * t * (3 - 2 * t);
    }

    private static float wrap(float yaw) {
        return yaw - 360F * (float) Math.floor((yaw + 180F) / 360F);
    }
}
