package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.function.BooleanSupplier;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Bounded latest-frame handoff. One producer publication and one synchronous
 * reader borrow may coexist. No foreign callback runs under the mailbox monitor.
 * All keys are actual identity tokens, including a fresh token for each frame
 * (a reused Minecraft render-state object is not a frame token).
 */
public final class SurveyFrameMailbox implements AutoCloseable {

    private static final int WORDS = SampleArchiveCodec.MAX_BLOCKS * SurveyRenderInstances.INTS_PER_INSTANCE;
    public static final long PAYLOAD_BYTES = 2L * WORDS * Integer.BYTES;

    public record Key(Object connection, Object world, Object survey, Object frame) {
        public Key {
            requireNonNull(connection);
            requireNonNull(world);
            requireNonNull(survey);
            requireNonNull(frame);
        }

        boolean matches(Key other) {
            return connection == other.connection && world == other.world
                    && survey == other.survey && frame == other.frame;
        }
    }

    @FunctionalInterface
    public interface Reader {
        /** Borrow the prefix only for this call; do not mutate or retain the array. */
        void read(int[] instances, int count);
    }

    private record Read(int[] data, int count) {}

    private final MemoryReservation charge;
    private int[] first = new int[WORDS];
    private int[] second = new int[WORDS];
    private int[] pending;
    private Key pendingKey;
    private int pendingCount;
    private int[] reading;
    private boolean closed;

    private SurveyFrameMailbox(MemoryReservation charge) {
        this.charge = charge;
    }

    public static Result<SurveyFrameMailbox, MemoryError> create(MemoryBudget budget) {
        return requireNonNull(budget).reserve(PAYLOAD_BYTES).andThen(reservation ->
                SurveyMapTransfer.retain(reservation,
                        owned -> ok(new SurveyFrameMailbox(owned)), MemoryReservation::close));
    }

    /**
     * Copy only the supplied prefix. Replaces an unconsumed publication but never
     * writes the reader's slot. Invalid requests leave the pending frame unchanged.
     * The caller owns a stable source during this bounded copy.
     */
    public synchronized boolean publish(Key key, int[] source, int count) {
        requireNonNull(key);
        if (closed || count < 0 || count > SampleArchiveCodec.MAX_BLOCKS
                || source == null || source.length < count * SurveyRenderInstances.INTS_PER_INSTANCE) {
            return false;
        }
        var target = reading == first ? second : first;
        System.arraycopy(source, 0, target, 0, count * SurveyRenderInstances.INTS_PER_INSTANCE);
        pending = target;
        pendingKey = key;
        pendingCount = count;
        return true;
    }

    /**
     * Claim the exact pending frame once. The callback executes outside the
     * monitor and may copy into render-owned staging; no deferred array reads.
     * Scope invalidation discards pending frames, not a callback already running.
     * A caller must still validate render eligibility at actual submission.
     */
    public boolean consume(Key expected, Reader reader) {
        return consume(expected, () -> true, reader);
    }

    /** Recheck external authorization around the claim; a revoked borrow is released. */
    public boolean consume(Key expected, BooleanSupplier current, Reader reader) {
        requireNonNull(expected);
        requireNonNull(current);
        requireNonNull(reader);
        if (!current.getAsBoolean()) {
            return false;
        }
        var borrowed = claim(expected);
        if (borrowed == null) {
            return false;
        }
        try {
            if (!current.getAsBoolean()) {
                return false;
            }
            reader.read(borrowed.data(), borrowed.count());
            return true;
        } finally {
            finishRead();
        }
    }

    private synchronized Read claim(Key expected) {
        if (closed || reading != null || pending == null || !pendingKey.matches(expected)) {
            return null;
        }
        var borrowed = new Read(pending, pendingCount);
        reading = pending;
        invalidate();
        return borrowed;
    }

    /** Drop the unpublished frame, including references to its scope. */
    public synchronized void invalidate() {
        pending = null;
        pendingKey = null;
        pendingCount = 0;
    }

    private synchronized void finishRead() {
        reading = null;
        if (closed) {
            releaseStorage();
        }
    }

    /** Closing is nonwaiting with respect to the reader; release after its borrow ends. */
    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        invalidate();
        if (reading == null) {
            releaseStorage();
        }
    }

    private void releaseStorage() {
        first = null;
        second = null;
        charge.close();
    }
}
