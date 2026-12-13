package io.github.f000nkkk.livingrealms.platform.render;

/** Detached, purely visual standing rest. No sleep collision or gameplay effect. */
public record CitizenRestPose(float weight, float headPitch, float armBreath) {
    public static final int HOLD_TICKS = 100;
    public static final int FADE_TICKS = 8;
    public static final CitizenRestPose AWAKE = new CitizenRestPose(0, 0, 0);

    /** Native clock encoded as a bounded transient cue, never saved. */
    public static long cue(long tick) {
        return Long.MIN_VALUE | Integer.toUnsignedLong((int) tick);
    }

    public static CitizenRestPose sample(long cue, long tick, float partialTick, int identityHash,
            boolean eligible) {
        if (!eligible || (cue & Long.MIN_VALUE) == 0) return AWAKE;
        int age = (int) tick - (int) cue;
        if (age < 0 || age >= HOLD_TICKS) return AWAKE;
        float t = age + Math.clamp(partialTick, 0F, 1F);
        float weight = smooth(t / FADE_TICKS) * smooth((HOLD_TICKS - t) / FADE_TICKS);
        float breath = (float) Math.sin((t + Math.floorMod(identityHash, 60)) * Math.PI / 30);
        return new CitizenRestPose(weight, (12F + 2F * breath) * weight, .025F * breath * weight);
    }

    private static float smooth(float value) {
        float t = Math.clamp(value, 0F, 1F);
        return t * t * (3 - 2 * t);
    }
}
