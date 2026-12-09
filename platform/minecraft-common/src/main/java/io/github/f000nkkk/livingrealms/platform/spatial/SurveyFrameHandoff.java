package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/**
 * Same-thread tick/frame handoff. Observation is scoped to actual identity,
 * not dimension equality. A missing hook cannot indefinitely suppress tick fallback.
 * The owner must clear a publication before changing the prepared native cache.
 */
public final class SurveyFrameHandoff<T> {

    public static final int MAX_TICKS_WITHOUT_FRAME = 4;

    private Object connection;
    private Object world;
    private int ticksSinceFrame;
    private Option<T> source = none();

    /**
     * Called for every eligible render tick, including the first after a world
     * change. True transfers submission to the recently observed frame hook.
     * False leaves submission with the tick collector.
     */
    public boolean publish(Object currentConnection, Object currentWorld, T value) {
        requireNonNull(currentConnection);
        requireNonNull(currentWorld);
        requireNonNull(value);
        source = none();
        if (connection != currentConnection || world != currentWorld) {
            reset();
            return false;
        }
        if (ticksSinceFrame >= MAX_TICKS_WITHOUT_FRAME) {
            return false;
        }
        ticksSinceFrame++;
        source = some(value);
        return true;
    }

    /**
     * Called at the actual frame hook before collection. A scope transition
     * observes the new hook but never returns a source from the old scope.
     * Multiple frames may read one unchanged tick publication.
     */
    public Option<T> observe(Object currentConnection, Object currentWorld) {
        requireNonNull(currentConnection);
        requireNonNull(currentWorld);
        if (connection != currentConnection || world != currentWorld) {
            reset();
            connection = currentConnection;
            world = currentWorld;
        }
        ticksSinceFrame = 0;
        return source;
    }

    /** Retire a source without losing evidence that the scoped hook is active. */
    public void clearSource() {
        source = none();
    }

    /** World/connection retirement also removes hook evidence. */
    public void reset() {
        clearSource();
        connection = null;
        world = null;
        ticksSinceFrame = 0;
    }
}
