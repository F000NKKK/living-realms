package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.List;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.foundation.memory.ByteColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScopeState;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/**
 * Owned, owner-confined historical survey categories. One LRMS byte per plan cell.
 * Borrows a plan only for advancement; committed categories remain readable
 * after the profile closes. No live world references or per-cell objects retained.
 */
public final class PlanInspectionMap implements AutoCloseable {

    private static final StraightSamplePlan.Observation[] CATEGORIES = StraightSamplePlan.Observation.values();

    private final MemoryScope scope;
    private final ByteColumn cells;
    private final StraightSamplePlan plan;
    private final PlanInspectionSession session;
    private int committed;
    private boolean advancing;

    private PlanInspectionMap(MemoryScope scope, ByteColumn cells, StraightSamplePlan plan) {
        this.scope = scope;
        this.cells = cells;
        this.plan = plan;
        this.session = new PlanInspectionSession(plan);
    }

    /** Reserve the complete admitted volume before performing any destination reads. */
    public static Result<PlanInspectionMap, MemoryError> create(StraightSamplePlan plan, MemoryBudget budget) {
        requireNonNull(plan).checkOpen();
        var scope = new MemoryScope(requireNonNull(budget), MemoryBackend.HEAP);
        boolean retained = false;
        try {
            var result = scope.allocateArena(plan.cellCount()).map(arena -> {
                var cells = arena.allocateByteColumn(plan.cellCount())
                        .ok().toOptional().orElseThrow();
                return new PlanInspectionMap(scope, cells, plan);
            });
            retained = result.isOk();
            return result;
        } finally {
            if (!retained) {
                scope.close();
            }
        }
    }

    public int cellCount() {
        checkOpen();
        return cells.length();
    }

    public int committedCells() {
        checkOpen();
        return committed;
    }

    /** None means not yet observed, distinct from an observed UNAVAILABLE cell. */
    public Option<StraightSamplePlan.Observation> observationAt(int index) {
        checkOpen();
        if (index < 0 || index >= cells.length()) {
            throw new IndexOutOfBoundsException(index);
        }
        return index < committed ? some(CATEGORIES[cells.get(index)]) : none();
    }

    /**
     * Reuses the existing sequential session. Writes to the uncommitted suffix
     * are provisional: callback failure leaves the published prefix unchanged,
     * and a retry overwrites the same suffix before publishing it.
     */
    public Result<StraightSamplePlan.Inspection, PlanInspectionSession.Error> advance(int maxReads,
            BlockSample.Reader reader, Predicate<SampleBlockState> isAir) {
        checkIdle();
        advancing = true;
        try {
            return session.advance(maxReads, reader, isAir,
                    (index, observation) -> cells.set(index, (byte) observation.ordinal()))
                    .inspect(value -> committed = value.next());
        } finally {
            advancing = false;
        }
    }

    /**
     * Historical placement candidates in the committed prefix only. Counts
     * exact desired block states, not inventory items or approved operations.
     * Call before retiring the borrowed profile. No destination reads.
     */
    public Result<List<RepeatingSampleProfile.StateCount>, MemoryError> placementCounts(MemoryBudget scratchBudget) {
        checkIdle();
        return plan.selectedStateCounts(committed,
                index -> cells.get(index) == StraightSamplePlan.Observation.PLACEMENT.ordinal(),
                requireNonNull(scratchBudget));
    }

    /** Example markers are read while the borrowed plan is still open. */
    public StraightSamplePlan.Markers markers() {
        checkOpen();
        return session.markers();
    }

    public void cancel() {
        checkIdle();
        session.cancel();
    }

    @Override
    public void close() {
        if (advancing) {
            throw new IllegalStateException("Cannot close during map advancement");
        }
        scope.close();
    }

    private void checkOpen() {
        if (scope.state() != MemoryScopeState.OPEN) {
            throw new IllegalStateException("Inspection map is closed");
        }
    }

    private void checkIdle() {
        checkOpen();
        if (advancing) {
            throw new IllegalStateException("Reentrant inspection map advancement");
        }
    }
}
