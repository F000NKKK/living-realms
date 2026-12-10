package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.HashSet;
import java.util.List;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterSiteSearch.Observation.*;

/**
 * Admission for a candidate building AND its pedestrian connection.
 * A clearable cell is only a detached preparation requirement, never a
 * permission to destroy a block. Caller must supply trusted, authorized
 * observations and a verified connected-network endpoint predicate.
 */
public final class ShelterSitePreparation {
    public static final int MAX_PATH_CELLS = 64;

    public enum Failure { INVALID_PATH, INVALID_SITE, SITE_BLOCKED, PATH_BLOCKED, INCOMPLETE, NO_CONNECTION }

    public record Proposal(ShelterPlan shelter, List<BlockPoint> path, int clearanceCount) {
        public Proposal {
            requireNonNull(shelter);
            path = List.copyOf(path);
        }
    }

    private ShelterSitePreparation() {}

    /**
     * Path points describe feet cells, beginning immediately outside the
     * entrance and ending on an existing accessible road/trail network.
     * Baseline is level, cardinal, two blocks of headroom, solid support.
     * The connection must exist or be buildable after authorized clearing.
     * No partial proposal is published on failure.
     */
    public static Result<Proposal, Failure> prepare(BlockPoint origin, int width, int depth,
            int wallHeight, Cuboid plot, List<BlockPoint> path, ShelterSiteSearch.Reader reader,
            Predicate<BlockPoint> connectedNetwork) {
        requireNonNull(path);
        requireNonNull(reader);
        requireNonNull(connectedNetwork);
        if (path.isEmpty() || path.size() > MAX_PATH_CELLS) {
            return err(Failure.INVALID_PATH);
        }
        var shape = ShelterPlan.create(origin, width, depth, wallHeight, plot);
        if (shape.isErr() || origin.y() <= plot.min().y() || origin.z() <= plot.min().z()) {
            return err(Failure.INVALID_SITE);
        }
        var plan = shape.ok().toOptional().orElseThrow();
        var entrance = new BlockPoint(origin.x() + width / 2, origin.y() + 1, origin.z() - 1);
        if (!path.getFirst().equals(entrance) || !validPath(path, plan.bounds(), plot)) {
            return err(Failure.INVALID_PATH);
        }
        if (!connectedNetwork.test(path.getLast())) {
            return err(Failure.NO_CONNECTION);
        }

        // Reuse the strict survey. A trusted clearable observation becomes
        // proposed clearance, but never becomes support. No block is changed.
        int[] clearance = {0};
        var prepared = ShelterSiteSearch.find(List.of(origin), width, depth, wallHeight, plot, point -> {
            var observed = requireNonNull(reader.read(point));
            if (observed == CLEARABLE) {
                clearance[0]++;
                return CLEAR;
            }
            return observed;
        });
        if (prepared.isErr()) {
            return err(prepared.err().toOptional().orElseThrow() == ShelterSiteSearch.Failure.INCOMPLETE
                    ? Failure.INCOMPLETE : Failure.SITE_BLOCKED);
        }

        // The first landing column was already inspected by the strict survey.
        for (int i = 1; i < path.size(); i++) {
            var feet = path.get(i);
            var support = requireNonNull(reader.read(new BlockPoint(feet.x(), feet.y() - 1, feet.z())));
            if (support == UNAVAILABLE) {
                return err(Failure.INCOMPLETE);
            }
            if (support != SUPPORT) {
                return err(Failure.PATH_BLOCKED);
            }
            for (int y = 0; y < 2; y++) {
                var cell = new BlockPoint(feet.x(), feet.y() + y, feet.z());
                var observed = requireNonNull(reader.read(cell));
                if (observed == UNAVAILABLE) {
                    return err(Failure.INCOMPLETE);
                }
                if (observed == CLEARABLE) {
                    clearance[0]++;
                } else if (observed != CLEAR) {
                    return err(Failure.PATH_BLOCKED);
                }
            }
        }
        return ok(new Proposal(plan, path, clearance[0]));
    }

    private static boolean validPath(List<BlockPoint> path, Cuboid building, Cuboid plot) {
        var seen = new HashSet<BlockPoint>();
        var previous = path.getFirst();
        for (var point : path) {
            if (!seen.add(point) || point.y() != previous.y()
                    || !plot.contains(point) || building.contains(point)) {
                return false;
            }
            previous = point;
        }
        for (int i = 1; i < path.size(); i++) {
            var from = path.get(i - 1);
            var to = path.get(i);
            if (Math.abs((long) from.x() - to.x()) + Math.abs((long) from.z() - to.z()) != 1) {
                return false;
            }
        }
        return true;
    }
}
