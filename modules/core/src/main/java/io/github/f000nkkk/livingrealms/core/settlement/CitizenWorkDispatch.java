package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Cold owner-thread dispatch from the existing detached population view.
 * No second citizen store, world reads, or retained work queue.
 * A choice is a proposal, not permission to move or modify terrain.
 */
public final class CitizenWorkDispatch {
    public enum Failure { OUTSIDE_TERRITORY, OCCUPIED, NO_WORKER, SNAPSHOT_LIMIT }

    public record Assignment(UUID citizen, CitizenRouteTask route) {}

    private CitizenWorkDispatch() {}

    public static Result<Assignment, Failure> select(UUID settlement, Cuboid territory,
            BlockPoint goal, long day, List<CitizenPosition.State> citizens, Predicate<UUID> busy) {
        return select(settlement, territory, goal, day, citizens, busy, false);
    }

    /** Propose the eligible adult already at the exact whole-block rest, without granting movement authority. */
    public static Result<Assignment, Failure> inspectLanding(UUID settlement, Cuboid territory,
            BlockPoint goal, long day, List<CitizenPosition.State> citizens, Predicate<UUID> busy) {
        return select(settlement, territory, goal, day, citizens, busy, true);
    }

    private static Result<Assignment, Failure> select(UUID settlement, Cuboid territory,
            BlockPoint goal, long day, List<CitizenPosition.State> citizens, Predicate<UUID> busy,
            boolean inspectLanding) {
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
        UUID best = null;
        UUID landingWorker = null;
        BlockPoint start = null;
        long bestDistance = Long.MAX_VALUE;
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
            if (best == null || distance < bestDistance || (distance == bestDistance && id.compareTo(best) < 0)) {
                best = id;
                start = point;
                bestDistance = distance;
            }
        }
        if (landingWorker != null) return ok(new Assignment(landingWorker, CitizenRouteTask.start(goal, goal)));
        return best == null ? err(Failure.NO_WORKER) : ok(new Assignment(best, CitizenRouteTask.start(start, goal)));
    }

    private static boolean adult(CitizenPosition.State state, long day) {
        return state.life() instanceof Some<CitizenLifeProfile>(var life)
                && life.birthDay() <= day && life.stage(day) == CitizenLifeProfile.Stage.ADULT;
    }
}
