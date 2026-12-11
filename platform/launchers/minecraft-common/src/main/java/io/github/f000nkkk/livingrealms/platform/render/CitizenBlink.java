package io.github.f000nkkk.livingrealms.platform.render;

/** Stateless client-only eyelid schedule, independent of the citizen simulation and cosmetics key. */
public enum CitizenBlink {
    OPEN,
    HALF,
    CLOSED;

    static final int MIN_PERIOD_TICKS = 68;
    static final int PERIOD_VARIANTS = 47;
    static final int BLINK_TICKS = 4;
    static final double MAX_DISTANCE_SQ = 16 * 16;
    private static final int PHASE_MIX = 0x9E3779B9;

    public static CitizenBlink at(int tick, int identityHash, double cameraDistanceSq) {
        if (tick < 0 || !Double.isFinite(cameraDistanceSq)
                || cameraDistanceSq < 0 || cameraDistanceSq > MAX_DISTANCE_SQ) {
            return OPEN;
        }
        int period = MIN_PERIOD_TICKS + Math.floorMod(identityHash, PERIOD_VARIANTS);
        int phase = Math.floorMod(Integer.rotateRight(identityHash * PHASE_MIX, 13), period);
        int position = (int) (((long) tick + phase) % period);
        if (position >= BLINK_TICKS) return OPEN;
        return position == 0 || position == BLINK_TICKS - 1 ? HALF : CLOSED;
    }
}
