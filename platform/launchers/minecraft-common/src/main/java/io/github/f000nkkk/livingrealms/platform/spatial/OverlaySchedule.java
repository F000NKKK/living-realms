package io.github.f000nkkk.livingrealms.platform.spatial;

/** Owner-thread round robin, spreading the existing overlay budget across server ticks. */
public final class OverlaySchedule {

    public static final int NO_PLAYER = -1;
    public static final int PERIOD_TICKS = 10;
    public static final int PLAYERS_PER_PERIOD = 4;

    private int phase;
    private int cursor;

    /**
     * Call once per server tick with the current online player count.
     * At most one index per tick and four per ten-tick cycle; no allocation.
     */
    public int next(int playerCount) {
        if (playerCount < 0) {
            throw new IllegalArgumentException("Invalid online player count");
        }
        int slot = phase;
        phase = (phase + 1) % PERIOD_TICKS;
        if (playerCount == 0) {
            cursor = 0;
            return NO_PLAYER;
        }
        if (slot >= Math.min(playerCount, PLAYERS_PER_PERIOD)) {
            return NO_PLAYER;
        }
        int index = cursor % playerCount;
        cursor = (index + 1) % playerCount;
        return index;
    }
}
