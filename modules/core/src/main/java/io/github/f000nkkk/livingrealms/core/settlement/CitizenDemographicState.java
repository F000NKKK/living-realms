package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.HashMap;
import java.util.UUID;
import java.util.function.Function;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.ScratchError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Independent owner-confined demographic clock and LRMS birth queue.
 * A trusted simulation owner must serialize changes to the citizen pool and
 * respect reserved child IDs. The callback commits or cancels an event only
 * after authoritative gameplay checks; this class does not implement birth policy.
 */
public final class CitizenDemographicState implements AutoCloseable {
    public sealed interface Failure permits Admission, MemoryRejected, ScratchRejected, QueueRejected {}
    public enum Admission implements Failure { CAPACITY, INVALID_EVENT, UNKNOWN_PARENT, CHILD_EXISTS }
    public record MemoryRejected(MemoryError cause) implements Failure {}
    public record ScratchRejected(ScratchError cause) implements Failure {}
    public record QueueRejected(CitizenBirthQueue.Rejection cause) implements Failure {}

    private final MemoryScope scope;
    private final CitizenBirthQueue queue;
    private long day;
    private boolean processing;

    private CitizenDemographicState(MemoryScope scope, CitizenBirthQueue queue, long day) {
        this.scope = scope;
        this.queue = queue;
        this.day = day;
    }

    /** Restore already archive-validated events in their next inspection order. */
    static Result<CitizenDemographicState, Failure> open(MemoryBudget budget, MemoryBackend backend,
            int capacity, long day, List<CitizenBirthEvent> events) {
        if (capacity <= 0 || capacity > CitizenSpatialArchive.MAX_PENDING_BIRTHS || day < 0) {
            throw new IllegalArgumentException("Invalid demographic capacity or day");
        }
        var values = List.copyOf(events);
        if (values.size() > capacity) return err(Admission.CAPACITY);
        var scope = new MemoryScope(budget, backend);
        boolean retained = false;
        try {
            var arena = scope.allocateArena(CitizenBirthQueue.memoryBytes(capacity));
            if (arena.isErr()) return err(new MemoryRejected(arena.err().toOptional().orElseThrow()));
            var allocated = CitizenBirthQueue.allocate(arena.ok().toOptional().orElseThrow(), capacity);
            if (allocated.isErr()) return err(new ScratchRejected(allocated.err().toOptional().orElseThrow()));
            var queue = allocated.ok().toOptional().orElseThrow();
            for (var event : values) {
                var scheduled = queue.schedule(event);
                if (scheduled.isErr()) return err(new QueueRejected(scheduled.err().toOptional().orElseThrow()));
            }
            var result = new CitizenDemographicState(scope, queue, day);
            retained = true;
            return ok(result);
        } finally {
            if (!retained) scope.close();
        }
    }

    public long day() {
        queue.size();
        return day;
    }

    public int pendingCount() {
        return queue.size();
    }

    public int pendingCountFor(UUID settlement) {
        return queue.countFor(settlement);
    }

    public java.util.Map<UUID, Integer> pendingBySettlement() {
        return queue.countBySettlement();
    }

    public boolean reserves(UUID child) {
        return queue.containsId(child);
    }

    public List<CitizenBirthEvent> snapshot() {
        return queue.snapshot();
    }

    /** New conception must use the current clock and actual parent membership. */
    public Result<CitizenBirthEvent, Failure> schedule(CitizenSpatialPool pool, CitizenBirthEvent event) {
        checkMutable();
        requireNonNull(pool);
        requireNonNull(event);
        if (event.conceivedDay() != day) return err(Admission.INVALID_EVENT);
        return restoreEvent(pool, event);
    }

    /** Validate and append a saved event without requiring conception on the current day. */
    Result<CitizenBirthEvent, Failure> restoreEvent(CitizenSpatialPool pool, CitizenBirthEvent event) {
        checkMutable();
        requireNonNull(pool);
        requireNonNull(event);
        return validateSavedEvent(pool, event).andThen(valid -> queue.schedule(valid).mapErr(QueueRejected::new));
    }

    private Result<CitizenBirthEvent, Failure> validateSavedEvent(CitizenSpatialPool pool, CitizenBirthEvent event) {
        if (event.conceivedDay() > day || !CitizenBirthEvent.schedule(event.settlement(), event.mother(),
                event.father(), event.conceivedDay()).equals(event)) return err(Admission.INVALID_EVENT);
        if (!pool.identity(event.mother()).isSomeAnd(parent -> parent.settlement().equals(event.settlement()))
                || !pool.identity(event.father()).isSomeAnd(parent -> parent.settlement().equals(event.settlement()))) {
            return err(Admission.UNKNOWN_PARENT);
        }
        if (pool.referenceFor(event.id()).isSome()) return err(Admission.CHILD_EXISTS);
        return ok(event);
    }

    void checkpointReady() {
        checkMutable();
    }

    /** Detached capture can be retried after the current birth pass commits. */
    void detachedCheckpointReady() throws java.io.IOException {
        queue.size();
        if (processing) throw new java.io.IOException("Demographic pass still in progress");
    }

    void writePending(CitizenSpatialPool pool, CitizenSpatialArchive.Writer writer) throws java.io.IOException {
        checkpointReady();
        queue.visit(event -> {
            var validation = validateSavedEvent(pool, event);
            if (validation.isErr()) throw new java.io.IOException("Inconsistent pending spatial birth: "
                    + validation.err().toOptional().orElseThrow());
            writer.writeBirth(event);
        });
    }

    public void advanceTo(long nextDay) {
        checkMutable();
        if (nextDay < day) throw new IllegalArgumentException("Demographic clock cannot go backwards");
        day = nextDay;
    }

    /** Whether the next bounded inspection can call a birth handler at the current day. */
    public boolean hasDueWithin(int budget) {
        return queue.hasDueWithin(day, budget);
    }

    /** Bounded inspection at the current clock, preserving retries and fairness. */
    public CitizenBirthQueue.Report process(int budget, Function<CitizenBirthEvent, CitizenBirthQueue.Outcome> handler) {
        checkMutable();
        requireNonNull(handler);
        processing = true;
        try {
            return queue.process(day, budget, handler);
        } finally {
            processing = false;
        }
    }

    /**
     * Complete due births using actual cross-partition parent components.
     * Resource and storage refusals keep the same event for a later inspection.
     * Biological/identity refusals cancel it; only a fully initialized child
     * completes the event. The trusted resource reader must not mutate the pool.
     */
    public CitizenBirthQueue.Report processBirths(CitizenSpatialPool pool, SettlementRegistry settlements,
            long seed, int budget, java.util.function.Predicate<UUID> resourcesAvailable) {
        requireNonNull(pool);
        requireNonNull(settlements);
        requireNonNull(resourcesAvailable);
        return process(budget, event -> resolveBirth(pool, settlements, seed, event,
                resourcesAvailable.test(event.settlement())));
    }

    /**
     * Capture authoritative supply once per settlement during this delivery pass.
     * Each completed birth converts a reservation to a resident; cancellation
     * releases a reservation, and retry leaves both counts intact. The initial
     * reader must include all outstanding reservations and must not mutate the pool.
     */
    public CitizenBirthQueue.Report processBirthsWithSupply(CitizenSpatialPool pool, SettlementRegistry settlements,
            long seed, int budget, Function<UUID, CitizenResourcePolicy.Supply> initialSupply) {
        requireNonNull(pool);
        requireNonNull(settlements);
        requireNonNull(initialSupply);
        var demand = new HashMap<UUID, CitizenResourcePolicy.Supply>();
        return process(budget, event -> {
            var settlement = event.settlement();
            var supply = demand.computeIfAbsent(settlement, id -> requireNonNull(initialSupply.apply(id)));
            if (supply.pendingBirths() == 0) {
                throw new IllegalArgumentException("Due event is missing its supply reservation");
            }
            var outcome = resolveBirth(pool, settlements, seed, event,
                    CitizenResourcePolicy.delivery(supply) == CitizenResourcePolicy.Decision.AVAILABLE);
            switch (outcome) {
                case COMPLETED -> demand.put(settlement, new CitizenResourcePolicy.Supply(supply.verified(),
                        supply.foodUnits(), supply.beds(), supply.residents() + 1, supply.pendingBirths() - 1));
                case CANCELLED -> demand.put(settlement, new CitizenResourcePolicy.Supply(supply.verified(),
                        supply.foodUnits(), supply.beds(), supply.residents(), supply.pendingBirths() - 1));
                case RETRY -> { }
            }
            return outcome;
        });
    }

    private CitizenBirthQueue.Outcome resolveBirth(CitizenSpatialPool pool, SettlementRegistry settlements,
            long seed, CitizenBirthEvent event, boolean resourcesAvailable) {
        var result = pool.completeBirth(settlements, seed, day, event, resourcesAvailable);
        if (result.isOk()) return CitizenBirthQueue.Outcome.COMPLETED;
        var failure = result.err().toOptional().orElseThrow();
        if (failure instanceof CitizenSpatialPool.BirthPlanning(var reason)) {
            return reason == CitizenBirthPlanner.Failure.INSUFFICIENT_RESOURCES
                    ? CitizenBirthQueue.Outcome.RETRY : CitizenBirthQueue.Outcome.CANCELLED;
        }
        return failure instanceof CitizenSpatialPool.BirthAdmission
                ? CitizenBirthQueue.Outcome.CANCELLED : CitizenBirthQueue.Outcome.RETRY;
    }

    private void checkMutable() {
        queue.size();
        if (processing) throw new IllegalStateException("Reentrant demographic mutation");
    }

    /** Close only demographic memory; the spatial pool has its own lifecycle. */
    @Override
    public void close() {
        scope.state();
        if (processing) throw new IllegalStateException("Cannot close while processing births");
        scope.close();
    }
}
