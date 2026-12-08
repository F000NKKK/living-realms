package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan.Observation;
import io.github.f000nkkk.livingrealms.foundation.memory.ByteColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScopeState;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/**
 * One owner-confined historical survey under an explicitly admitted scope and ID.
 * Network ingress must establish the live connection/session before creation or acceptance.
 * No pending pages, retained packets, world reads, or per-cell object storage.
 */
public final class ClientSurveyMap implements AutoCloseable {

    public sealed interface Failure permits Admission, MemoryRejected {}
    public enum Admission implements Failure { INVALID_BOUNDS, SCOPE, RANGE, ORDER }
    public record MemoryRejected(MemoryError cause) implements Failure {}

    private static final Observation[] CATEGORIES = Observation.values();

    private final SurveyPageDelivery.Scope expected;
    private final UUID surveyId;
    private final MemoryScope scope;
    private final ByteColumn cells;
    private int committed;

    private ClientSurveyMap(SurveyPageDelivery.Scope expected, UUID surveyId, MemoryScope scope, ByteColumn cells) {
        this.expected = expected;
        this.surveyId = surveyId;
        this.scope = scope;
        this.cells = cells;
    }

    /** Reserve the exact admitted volume before copying any network observations. */
    public static Result<ClientSurveyMap, Failure> create(SurveyPageDelivery.Scope expected, UUID surveyId,
            MemoryBudget budget) {
        requireNonNull(expected);
        requireNonNull(surveyId);
        requireNonNull(budget);
        if (!expected.bounds().fitsVolume(SampleArchiveCodec.MAX_BLOCKS)) {
            return err(Admission.INVALID_BOUNDS);
        }
        int count = (int) expected.bounds().volume();
        var scope = new MemoryScope(budget, MemoryBackend.HEAP);
        boolean retained = false;
        try {
            var result = scope.allocateArena(count).<Failure>mapErr(MemoryRejected::new).map(arena ->
                    new ClientSurveyMap(expected, surveyId, scope,
                            arena.allocateByteColumn(count).ok().toOptional().orElseThrow()));
            retained = result.isOk();
            return result;
        } finally {
            if (!retained) {
                scope.close();
            }
        }
    }

    /** Refused pages leave the committed prefix unchanged; duplicates and gaps are not buffered. */
    public Result<Unit, Admission> accept(SurveyPageDelivery delivery) {
        checkOpen();
        requireNonNull(delivery);
        if (!delivery.matches(expected, surveyId)) {
            return err(Admission.SCOPE);
        }
        var page = delivery.page();
        int count = page.observations().size();
        if (page.total() != cells.length() || !SurveyPageCodec.validRange(page.total(), page.start(), count)) {
            return err(Admission.RANGE);
        }
        if (page.start() != committed) {
            return err(Admission.ORDER);
        }
        for (int offset = 0; offset < count; offset++) {
            // Local storage only; wire category numbers are independently defined by the codec.
            cells.set(committed + offset, (byte) page.observations().get(offset).ordinal());
        }
        committed += count;
        return ok();
    }

    public int cellCount() {
        checkOpen();
        return cells.length();
    }

    public int committedCells() {
        checkOpen();
        return committed;
    }

    public boolean isComplete() {
        return committedCells() == cells.length();
    }

    /** Unvisited cells are distinct from an observed UNAVAILABLE block. */
    public Option<Observation> observationAt(int index) {
        checkOpen();
        if (index < 0 || index >= cells.length()) {
            throw new IndexOutOfBoundsException(index);
        }
        return index < committed ? some(committedObservationAt(index)) : none();
    }

    /** Package-local projection hot path; caller has already bounded the committed prefix. */
    Observation committedObservationAt(int index) {
        return CATEGORIES[cells.get(index)];
    }

    @Override
    public void close() {
        scope.close();
    }

    private void checkOpen() {
        if (scope.state() != MemoryScopeState.OPEN) {
            throw new IllegalStateException("Client survey map is closed");
        }
    }
}
