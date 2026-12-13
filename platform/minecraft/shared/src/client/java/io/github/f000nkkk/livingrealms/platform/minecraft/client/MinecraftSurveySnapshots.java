package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import java.util.function.ToIntFunction;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.foundation.config.ExperimentalFeatures;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.ProcessMemoryBudget;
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
    static final boolean ENABLED = ExperimentalFeatures.surveyGpuEnabled();
    private static final int WORDS = SampleArchiveCodec.MAX_BLOCKS * SurveyRenderInstances.INTS_PER_INSTANCE;
    private static final long SCRATCH_BYTES = (long) WORDS * Integer.BYTES;
    private static final MemoryBudget BUDGET = ProcessMemoryBudget.child(SCRATCH_BYTES + SurveyFrameMailbox.PAYLOAD_BYTES);
    private record Storage(MemoryReservation scratchCharge, int[] scratch, SurveyFrameMailbox mailbox) {}

    private static volatile Storage storage;
    private static volatile SurveyFrameMailbox.Key authorized;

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
        authorized = null;
        var current = storage;
        if (current != null) {
            current.mailbox().invalidate();
        }
    }

    static void clear() {
        authorized = null;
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
            authorized = key;
            carrier.livingrealms$surveyFrameKey(key);
        }
    }

    /** Render owner only reads extracted state and the producer's volatile authorization. */
    static SurveyFrameMailbox.Key key(LevelRenderState state) {
        if (!ENABLED || !((Object) state instanceof SurveyFrameState carrier)) {
            return null;
        }
        var key = carrier.livingrealms$surveyFrameKey();
        return key != null && isCurrent(state, key) ? key : null;
    }

    static boolean isCurrent(LevelRenderState state, SurveyFrameMailbox.Key key) {
        return key != null && key == authorized
                && (Object) state instanceof SurveyFrameState carrier
                && carrier.livingrealms$surveyFrameKey() == key;
    }

    /** Claim once, with authorization checked both before and after the claim. */
    static boolean consume(LevelRenderState state, SurveyFrameMailbox.Key key,
            SurveyFrameMailbox.Reader reader) {
        var current = storage;
        return current != null && current.mailbox().consume(key,
                () -> isCurrent(state, key), reader);
    }
}
