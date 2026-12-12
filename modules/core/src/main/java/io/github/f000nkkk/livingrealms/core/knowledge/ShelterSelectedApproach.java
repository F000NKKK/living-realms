package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.IOException;
import java.nio.file.Path;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** One authenticated schedule leased by the trusted host; not a world-write authority. */
public final class ShelterSelectedApproach {
    public sealed interface Failure permits Rejected, WorkRejected {}
    public enum Rejected implements Failure { SEQUENCE_DIVERGES, STALE_PLAN }
    public record WorkRejected(ShelterWorkReservations.Failure cause) implements Failure {}

    public record Approach(ShelterWorkReservations.RoutingTarget target, BlockPoint stance, BlockPoint refuge) {}

    /** A placement's identity within one already verified sequence; not evidence of progress. */
    public record ScheduledPlacement(String sequenceIdentity, int ordinal, ShelterBuildPlan.Placement placement,
            Option<Integer> predecessorCellIndex) {}

    private final ShelterPlacementJournal.SavedPlan approved;
    private final ShelterPlacementJournal.SavedSchedule schedule;
    private final int canonicalPrefix;
    private final String sequenceIdentity;

    private ShelterSelectedApproach(ShelterPlacementJournal.SavedPlan approved,
            ShelterPlacementJournal.SavedSchedule schedule, String sequenceIdentity) {
        this.approved = approved;
        this.schedule = schedule;
        this.sequenceIdentity = sequenceIdentity;
        int prefix = 0;
        var plan = approved.requirements().plan();
        for (int index = 0; index < plan.cellCount(); index++) {
            if (plan.cellAt(index).block().isNone()) continue;
            if (schedule.placements().get(prefix).cellIndex() != index) break;
            prefix++;
        }
        canonicalPrefix = prefix;
    }

    /** Cold load only; the host supplies the independent approved digest. */
    public static ShelterSelectedApproach load(Path path, ShelterPlacementJournal.SavedPlan approved,
            String expectedIdentity) throws IOException {
        return new ShelterSelectedApproach(approved, ShelterPlacementJournal.loadSchedule(path, approved, expectedIdentity),
                expectedIdentity);
    }

    /**
     * Describe any ordinal in this independently approved sequence, including
     * those beyond the canonical prefix. The predecessor is the previous paid
     * cell in this sequence, not a confirmed placement or a legacy index minus one.
     */
    public Option<ScheduledPlacement> scheduledPlacement(int ordinal) {
        if (ordinal < 0 || ordinal >= schedule.placements().size()) return none();
        Option<Integer> predecessor = ordinal == 0 ? none()
                : some(schedule.placements().get(ordinal - 1).cellIndex());
        return some(new ScheduledPlacement(sequenceIdentity, ordinal, schedule.placements().get(ordinal), predecessor));
    }

    boolean matches(ShelterPlacementJournal.SelectedCheckpoint checkpoint) {
        return scheduledPlacement(checkpoint.ordinal()).isSomeAnd(step ->
                step.sequenceIdentity().equals(checkpoint.sequenceIdentity())
                && step.placement().cellIndex() == checkpoint.intent().cellIndex()
                && approved.matches(checkpoint.intent()));
    }

    /**
     * Match only the paid cells preceding this exact checkpoint in the selected order.
     * A saved geometry match is not proof of when or how a previous block was placed.
     */
    public boolean verifySavedPredecessors(ShelterPlacementJournal.SelectedCheckpoint checkpoint,
            ShelterPlacementJournal.PrefixReader reader) {
        requireNonNull(checkpoint);
        requireNonNull(reader);
        if (!matches(checkpoint)) return false;
        var plan = approved.requirements().plan();
        for (int ordinal = 0; ordinal < checkpoint.ordinal(); ordinal++) {
            var cell = plan.cellAt(schedule.placements().get(ordinal).cellIndex());
            if (reader.read(approved.dimension(), cell) != ShelterPlacementJournal.PrefixObservation.MATCH) {
                return false;
            }
        }
        return true;
    }

    /**
     * A durable canonical cursor cannot be interpreted as a selected ordinal.
     * Permit only the common paid prefix and only when this exact next cell is
     * the live claim's cursor. Legacy clearance remains a separate operation.
     * Neither a route arrival nor this query advances the order.
     */
    public Result<Approach, Failure> next(ShelterWorkReservations work, int ordinal, NamespacedId dimension) {
        requireNonNull(work);
        if (!approved.dimension().equals(requireNonNull(dimension))) return err(Rejected.STALE_PLAN);
        if (ordinal < 0 || ordinal >= canonicalPrefix) return err(Rejected.SEQUENCE_DIVERGES);
        var entry = schedule.placements().get(ordinal);
        return work.routingTarget(approved)
                .<Failure>mapErr(WorkRejected::new)
                .andThen(target -> {
                    var step = target.pending().step();
                    if (!approved.settlement().equals(step.settlement()) || entry.cellIndex() != step.index()) {
                        return err(Rejected.STALE_PLAN);
                    }
                    return ok(new Approach(target, entry.stance(), schedule.refuge()));
                });
    }
}
