package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Cold owner-thread dispatch from the existing detached population view.
 * No second citizen store, world reads, or retained work queue.
 * A choice is a proposal, not permission to move or modify terrain.
 */
public final class CitizenWorkDispatch {
    public enum Failure { OUTSIDE_TERRITORY, OCCUPIED, NO_WORKER, SNAPSHOT_LIMIT }

    public record Assignment(UUID citizen, CitizenRouteTask route) {}

    private record Candidate(UUID citizen, BlockPoint start, long cost, long distance, int experience, boolean certified) {}

    // Skill rank gives at most four blocks of preference; a relevant certificate adds one.
    // Ties prefer shorter travel, relevant experience, certification, then stable UUID.
    private static final Comparator<Candidate> PREFERENCE = Comparator.comparingLong(Candidate::cost)
            .thenComparingLong(Candidate::distance)
            .thenComparing(Comparator.comparingInt(Candidate::experience).reversed())
            .thenComparing(Comparator.comparing(Candidate::certified).reversed())
            .thenComparing(Candidate::citizen);

    private CitizenWorkDispatch() {}

    public static Result<Assignment, Failure> select(UUID settlement, Cuboid territory,
            BlockPoint goal, long day, List<CitizenPosition.State> citizens, Predicate<UUID> busy) {
        return select(settlement, territory, goal, day, citizens, busy, false, none());
    }

    /** Propose the eligible adult already at the exact whole-block rest, without granting movement authority. */
    public static Result<Assignment, Failure> inspectLanding(UUID settlement, Cuboid territory,
            BlockPoint goal, long day, List<CitizenPosition.State> citizens, Predicate<UUID> busy) {
        return select(settlement, territory, goal, day, citizens, busy, true, none());
    }

    /** Prefer relevant skill within the existing local search window. */
    public static Result<Assignment, Failure> selectForTrade(UUID settlement, Cuboid territory,
            BlockPoint goal, long day, List<CitizenPosition.State> citizens, Predicate<UUID> busy,
            CitizenSkills.Trade trade) {
        return select(settlement, territory, goal, day, citizens, busy, false, some(requireNonNull(trade)));
    }

    /** An eligible resident already on the landing keeps priority over incoming workers. */
    public static Result<Assignment, Failure> inspectLandingForTrade(UUID settlement, Cuboid territory,
            BlockPoint goal, long day, List<CitizenPosition.State> citizens, Predicate<UUID> busy,
            CitizenSkills.Trade trade) {
        return select(settlement, territory, goal, day, citizens, busy, true, some(requireNonNull(trade)));
    }

    private static Result<Assignment, Failure> select(UUID settlement, Cuboid territory,
            BlockPoint goal, long day, List<CitizenPosition.State> citizens, Predicate<UUID> busy,
            boolean inspectLanding, Option<CitizenSkills.Trade> trade) {
        requireNonNull(settlement);
        requireNonNull(territory);
        requireNonNull(goal);
        requireNonNull(citizens);
        requireNonNull(busy);
        if (day < 0) throw new IllegalArgumentException("Negative simulation day");
        if (citizens.size() > CitizenPopulation.MAX_ADMISSION_ROWS) return err(Failure.SNAPSHOT_LIMIT);
        if (!territory.contains(goal) || goal.y() <= territory.min().y() || goal.y() >= territory.max().y()) {
            return err(Failure.OUTSIDE_TERRITORY);
        }
        Candidate best = null;
        UUID landingWorker = null;
        for (var state : citizens) {
            if (!(state.position() instanceof Some<BlockPoint>(var point))) continue;
            // Occupied goals never dispatch a second worker. The inspection
            // variant may describe a zero-step route for the adult already there.
            UUID id = state.identity().citizen();
            if (point.equals(goal)) {
                if (!inspectLanding || landingWorker != null || state.restOffset() != 0
                        || !state.identity().settlement().equals(settlement)
                        || !adult(state, day) || busy.test(id)) return err(Failure.OCCUPIED);
                landingWorker = id;
                continue;
            }
            if (!state.identity().settlement().equals(settlement) || !territory.contains(point)
                    || point.y() != goal.y() || !adult(state, day) || busy.test(id)) continue;
            long dx = Math.abs((long) point.x() - goal.x());
            long dz = Math.abs((long) point.z() - goal.z());
            // The native route search currently requires its goal inside this local window.
            if (dx > CitizenPathSearch.HORIZONTAL_RADIUS || dz > CitizenPathSearch.HORIZONTAL_RADIUS) continue;
            long distance = dx + dz;
            var skills = state.skills().unwrapOr(CitizenSkills.EMPTY);
            int experience = trade.map(skills::experience).unwrapOr(0);
            int bonus = trade.map(value -> skills.rank(value).ordinal()).unwrapOr(0);
            boolean certified = trade.isSomeAnd(value -> experience >= CitizenEducation.CERTIFICATE_XP
                    && state.education().isSomeAnd(evidence -> evidence.qualification(value,
                            state.life().toOptional().orElseThrow(), day) == CitizenEducation.Qualification.CERTIFIED));
            var candidate = new Candidate(id, point, distance - bonus - (certified ? 1 : 0), distance, experience, certified);
            if (best == null || PREFERENCE.compare(candidate, best) < 0) best = candidate;
        }
        if (landingWorker != null) return ok(new Assignment(landingWorker, CitizenRouteTask.start(goal, goal)));
        return best == null ? err(Failure.NO_WORKER)
                : ok(new Assignment(best.citizen(), CitizenRouteTask.start(best.start(), goal)));
    }

    private static boolean adult(CitizenPosition.State state, long day) {
        return state.life() instanceof Some<CitizenLifeProfile>(var life)
                && life.isAdultAt(day);
    }
}
