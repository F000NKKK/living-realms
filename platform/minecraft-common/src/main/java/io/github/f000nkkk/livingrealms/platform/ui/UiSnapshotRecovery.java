package io.github.f000nkkk.livingrealms.platform.ui;

import static java.util.Objects.requireNonNull;

/** Paces read-only snapshot renewal while a screen is open. Never retries an action. */
public final class UiSnapshotRecovery {

    private final int idleTicks;
    private final int retryTicks;
    private int age;
    private int cooldown;

    public UiSnapshotRecovery(int idleTicks, int retryTicks) {
        if (idleTicks <= 0 || retryTicks <= 0) {
            throw new IllegalArgumentException("Invalid snapshot recovery interval");
        }
        this.idleTicks = idleTicks;
        this.retryTicks = retryTicks;
    }

    /** Advance once per eligible client tick; wait for any outstanding domain response first. */
    public void tick(boolean awaitingAction, boolean missingSnapshot, Runnable recover) {
        requireNonNull(recover);
        if (cooldown > 0) {
            cooldown--;
        }
        if (awaitingAction) {
            return;
        }
        if (age < idleTicks) {
            age++;
        }
        if (cooldown == 0 && (missingSnapshot || age == idleTicks)) {
            cooldown = retryTicks;
            recover.run();
        }
    }

    /** Only a fresh authoritative snapshot or a closed screen resets the timer. */
    public void reset() {
        age = 0;
        cooldown = 0;
    }
}
