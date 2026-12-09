package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import java.util.function.ToIntFunction;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.foundation.config.ExperimentalFeatures;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyFrameMailbox;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyRenderInstances;
import net.minecraft.client.renderer.state.level.LevelRenderState;

/**
 * Opt-in extraction snapshot only; no GPU commands or Gizmos suppression.
 * Producer methods belong to the existing same-thread extraction/tick owner.
 * The future renderer may borrow on another thread via the mailbox.
 */
final class MinecraftSurveySnapshots {
    static final boolean ENABLED = ExperimentalFeatures.enabled();
    private static final int WORDS = SampleArchiveCodec.MAX_BLOCKS * SurveyRenderInstances.INTS_PER_INSTANCE;
    private static final long SCRATCH_BYTES = (long) WORDS * Integer.BYTES;
    private static final MemoryBudget BUDGET = new MemoryBudget(SCRATCH_BYTES + SurveyFrameMailbox.PAYLOAD_BYTES);
    private record Storage(MemoryReservation scratchCharge, int[] scratch, SurveyFrameMailbox mailbox) {}

    private static volatile Storage storage;

    private MinecraftSurveySnapshots() {}

    private static Storage allocate() {
        var admitted = BUDGET.reserve(SCRATCH_BYTES);
        if (admitted.isErr()) {
            return null;
        }
        var charge = admitted.ok().toOptional().orElseThrow();
        try {
            var scratch = new int[WORDS];
            var mailbox = SurveyFrameMailbox.create(BUDGET);
            if (mailbox.isErr()) {
                charge.close();
                return null;
            }
            return new Storage(charge, scratch, mailbox.ok().toOptional().orElseThrow());
        } catch (RuntimeException | Error failure) {
            charge.close();
            throw failure;
        }
    }

    /** Invalidate the previous publication before a reused render state is populated. */
    static void begin(LevelRenderState state) {
        if (!ENABLED) {
            return;
        }
        if ((Object) state instanceof SurveyFrameState carrier) {
            carrier.livingrealms$surveyFrameKey(null);
        }
        invalidate();
    }

    static void invalidate() {
        var current = storage;
        if (current != null) {
            current.mailbox().invalidate();
        }
    }

    static void clear() {
        var current = storage;
        storage = null;
        if (current != null) {
            current.mailbox().close();
            current.scratchCharge().close();
        }
    }

    static void capture(LevelRenderState state, Object connection, Object world, Object survey,
            ToIntFunction<int[]> fill) {
        if (!ENABLED || !((Object) state instanceof SurveyFrameState carrier)) {
            return;
        }
        var current = storage;
        if (current == null) {
            current = allocate();
            if (current == null) {
                return;
            }
            storage = current;
        }
        int count = fill.applyAsInt(current.scratch());
        // The fresh token is never the reused render state's identity.
        var key = new SurveyFrameMailbox.Key(connection, world, survey, new Object());
        if (current.mailbox().publish(key, current.scratch(), count)) {
            carrier.livingrealms$surveyFrameKey(key);
        }
    }

    /**
     * Render-stage contract. Caller must supply the live authorized scope and
     * guarantee the vanilla state is not being reused during this render pass.
     * No consumer is registered yet. A missing/stale/claimed snapshot refuses.
     */
    static boolean consume(LevelRenderState state, Object connection, Object world, Object survey,
            SurveyFrameMailbox.Reader reader) {
        var current = storage;
        if (current == null || !((Object) state instanceof SurveyFrameState carrier)) {
            return false;
        }
        var key = carrier.livingrealms$surveyFrameKey();
        if (key == null || key.connection() != connection || key.world() != world || key.survey() != survey) {
            return false;
        }
        return current.mailbox().consume(key, reader);
    }
}
