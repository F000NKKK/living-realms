package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;

import static java.util.Objects.requireNonNull;

/** Owner-thread save cadence. An unsuccessful save leaves the session dirty. */
public final class ZoneAutosave {

    public static final int DEFAULT_INTERVAL_TICKS = 1200;

    private final int interval;
    private int remaining;

    public ZoneAutosave(int interval) {
        if (interval <= 0) {
            throw new IllegalArgumentException("Invalid zone autosave interval");
        }
        this.interval = interval;
        remaining = interval;
    }

    /** At most one save per interval, even when I/O fails. Clean sessions do not write. */
    public void tick(WorldZoneSession session) throws IOException {
        requireNonNull(session);
        if (--remaining > 0) {
            return;
        }
        remaining = interval;
        session.save();
    }
}
