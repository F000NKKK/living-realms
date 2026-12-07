package io.github.f000nkkk.livingrealms.platform.ui;

/** Client-tick gate for reacquiring a HUD after held-item or server-scope changes. */
public final class UiHudReacquisition {

    private final int settleTicks;
    private final int missingLimit;
    private int stableTicks;
    private int missingTicks;

    public UiHudReacquisition(int settleTicks, int missingLimit) {
        if (settleTicks <= 0 || missingLimit <= 0) {
            throw new IllegalArgumentException("Invalid HUD reacquisition limits");
        }
        this.settleTicks = settleTicks;
        this.missingLimit = missingLimit;
    }

    /** Wait for vanilla slot synchronization after returning to eligible gameplay. */
    public boolean readyToOpen(boolean eligible) {
        if (!eligible) {
            stableTicks = 0;
            return false;
        }
        if (stableTicks < settleTicks) {
            stableTicks++;
        }
        return stableTicks == settleTicks;
    }

    /** Abandon an unanswered read-only recovery instead of polling a revoked scope forever. */
    public boolean shouldReopen(boolean liveHud, boolean missingSnapshot) {
        if (!liveHud || !missingSnapshot) {
            missingTicks = 0;
            return false;
        }
        if (missingTicks < missingLimit) {
            missingTicks++;
        }
        return missingTicks == missingLimit;
    }

    public void reset() {
        stableTicks = 0;
        missingTicks = 0;
    }
}
