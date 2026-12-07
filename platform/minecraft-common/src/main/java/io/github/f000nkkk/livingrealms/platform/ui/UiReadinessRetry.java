package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.function.BooleanSupplier;

import static java.util.Objects.requireNonNull;

/** Client-tick readiness retry pacing. Never used for domain mutations. */
public final class UiReadinessRetry {

    private final int intervalTicks;
    private int remaining;
    private boolean sent;
    private boolean confirmed;

    public UiReadinessRetry(int intervalTicks) {
        if (intervalTicks <= 0) {
            throw new IllegalArgumentException("Invalid UI readiness interval");
        }
        this.intervalTicks = intervalTicks;
    }

    /** At most one attempt per interval, including transport refusals and exceptions. */
    public void tick(BooleanSupplier announce) {
        requireNonNull(announce);
        if (confirmed) {
            return;
        }
        if (remaining > 0) {
            remaining--;
            return;
        }
        remaining = intervalTicks - 1;
        if (announce.getAsBoolean()) {
            sent = true;
        }
    }

    /** Only an authoritative response to an actually submitted announcement confirms readiness. */
    public boolean confirm() {
        if (!sent) {
            return false;
        }
        confirmed = true;
        return true;
    }

    public void reset() {
        remaining = 0;
        sent = false;
        confirmed = false;
    }
}
