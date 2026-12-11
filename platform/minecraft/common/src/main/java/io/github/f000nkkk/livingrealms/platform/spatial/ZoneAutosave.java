package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.Path;

import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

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
        if (due()) {
            session.save();
        }
    }

    /** Same cadence for the complete world checkpoint; no per-tick callback allocation. */
    public void tick(WorldZoneSession session, SampleCaptureService knowledge, Path knowledgePath) throws IOException {
        requireNonNull(session);
        requireNonNull(knowledge);
        requireNonNull(knowledgePath);
        if (due()) {
            session.save(knowledge, knowledgePath);
        }
    }

    /** Poll every tick; admit a new immutable checkpoint only on the existing cadence. */
    public Result<Unit, WorldCheckpoint.Failure> tick(WorldCheckpoint checkpoint) {
        requireNonNull(checkpoint);
        boolean scheduled = due();
        var outcome = checkpoint.poll();
        if (outcome.isErr() || !scheduled) {
            return outcome;
        }
        return checkpoint.request();
    }

    private boolean due() {
        if (--remaining > 0) {
            return false;
        }
        remaining = interval;
        return true;
    }
}
