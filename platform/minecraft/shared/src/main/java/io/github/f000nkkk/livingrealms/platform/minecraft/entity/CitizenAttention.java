package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

/** Transient presentation cue replicated as one value; does not move the logical citizen. */
public record CitizenAttention(boolean hit, float yaw, float pitch, float look, float recoil,
        float greetingArm, float greetingNod) {
    private static final long PRESENT = Long.MIN_VALUE;
    private static final long HIT = 1L << 62;
    private static final long GREETING = 1L << 61;
    private static final long RESPONSE = 1L << 60;
    private static final long PLAY = 1L << 59;
    private static final int HIT_TICKS = 10;
    private static final int SOUND_TICKS = 22;
    private static final int GREETING_TICKS = 28;
    private static final int ANGLE_SCALE = 128;

    static long encode(long tick, boolean hit, float yaw, float pitch) {
        long azimuth = Math.round(wrap(yaw) * ANGLE_SCALE) & 0xffffL;
        long elevation = Math.round(Math.clamp(pitch, -90F, 90F)) & 0xffL;
        return PRESENT | (hit ? HIT : 0L) | elevation << 48 | azimuth << 32
                | Integer.toUnsignedLong((int) tick);
    }

    static long encodeGreeting(long tick, boolean response, float yaw, float pitch) {
        return encode(tick, false, yaw, pitch) | GREETING | (response ? RESPONSE : 0L);
    }

    static long encodePlay(long tick, boolean response, float yaw, float pitch) {
        return encodeGreeting(tick, response, yaw, pitch) | PLAY;
    }

    static boolean greetingCue(long cue) {
        return (cue & GREETING) != 0;
    }

    private static int duration(long cue) {
        return (cue & HIT) != 0 ? HIT_TICKS : greetingCue(cue) ? GREETING_TICKS : SOUND_TICKS;
    }

    static boolean active(long cue, long tick) {
        if ((cue & PRESENT) == 0) return false;
        int age = (int) tick - (int) cue;
        return age >= 0 && age < duration(cue);
    }

    static boolean hitActive(long cue, long tick) {
        return (cue & HIT) != 0 && active(cue, tick);
    }

    static CitizenAttention sample(long cue, long tick, float partialTick) {
        if (!active(cue, tick)) return null;
        float age = (int) tick - (int) cue + Math.clamp(partialTick, 0F, 1F);
        boolean hit = (cue & HIT) != 0;
        int duration = duration(cue);
        float look = smooth(age / 3F) * smooth((duration - age) / 8F);
        // A fast contact, then a soft recovery. The physical collision and
        // route stay in their authoritative positions.
        float recoil = hit ? smooth(age / 1.5F) * smooth((HIT_TICKS - age) / 8.5F) : 0;
        // A small raised hand from the initiator and a delayed nod from the
        // responder. Existing sound and hit cues never acquire social motion.
        boolean greeting = !hit && greetingCue(cue);
        float arm = greeting && (cue & RESPONSE) == 0
                ? smooth((age - 2F) / 5F) * smooth((21F - age) / 7F) : 0F;
        float nod = greeting && (cue & RESPONSE) != 0
                ? smooth((age - 6F) / 5F) * smooth((23F - age) / 7F) : 0F;
        if (greeting && (cue & PLAY) != 0) {
            // Children mirror a quick pair of hand gestures with a small delay.
            float phase = age - ((cue & RESPONSE) != 0 ? 5F : 0F);
            arm = Math.max(playPulse(phase - 1F), playPulse(phase - 12F));
            nod = .5F * arm;
        }
        return new CitizenAttention(hit, (short) (cue >>> 32) / (float) ANGLE_SCALE,
                (byte) (cue >>> 48), look, recoil, arm, nod);
    }

    public float relativeYaw(float bodyYaw) {
        return Math.clamp(wrap(yaw - bodyYaw), -68F, 68F);
    }

    public float relativePitch() {
        return Math.clamp(pitch, -32F, 32F);
    }

    private static float playPulse(float age) {
        return smooth(age / 3F) * smooth((10F - age) / 4F);
    }

    private static float smooth(float value) {
        float t = Math.clamp(value, 0F, 1F);
        return t * t * (3 - 2 * t);
    }

    private static float wrap(float yaw) {
        return yaw - 360F * (float) Math.floor((yaw + 180F) / 360F);
    }
}
