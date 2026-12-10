package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Bounded flat pedestrian corridor search. No loading, clearing or placement. */
public final class TrailRouteSearch {
    public static final int RADIUS = 16;
    public static final int SIDE = 2 * RADIUS + 1;
    public static final int MAX_CELLS = SIDE * SIDE;
    public static final long SCRATCH_BYTES = (long) MAX_CELLS * 2 * Integer.BYTES;
    private static final int CENTER = RADIUS * SIDE + RADIUS;
    private static final int UNVISITED = -1;
    private static final int REJECTED = -2;
    private static final int[] DX = {1, -1, 0, 0};
    private static final int[] DZ = {0, 0, 1, -1};

    public enum Observation { PASSABLE, CLEARABLE, BLOCKED, UNAVAILABLE }
    public enum Failure { INVALID_START, NO_ROUTE, INCOMPLETE, MEMORY_REFUSED, START_BLOCKED }

    @FunctionalInterface
    public interface Reader {
        /** Validate support, two-block clearance and authority for any required clearing. */
        Observation read(BlockPoint feet);
    }

    private TrailRouteSearch() {}

    /**
     * Find a shortest known traversable corridor to a trusted connected-network
     * endpoint. Clearable is traversable for planning only; no clearing is performed.
     * The excluded building footprint cannot be entered. Limit is 64 feet cells.
     */
    public static Result<List<BlockPoint>, Failure> find(Cuboid plot, Cuboid excluded, BlockPoint start,
            MemoryBudget budget, Reader reader, Predicate<BlockPoint> connectedNetwork) {
        requireNonNull(plot);
        requireNonNull(excluded);
        requireNonNull(start);
        requireNonNull(budget);
        requireNonNull(reader);
        requireNonNull(connectedNetwork);
        if (!plot.contains(start) || start.y() <= plot.min().y() || start.y() >= plot.max().y()
                || excluded.contains(start)) {
            return err(Failure.INVALID_START);
        }
        var initial = requireNonNull(reader.read(start));
        if (initial == Observation.UNAVAILABLE) return err(Failure.INCOMPLETE);
        if (initial == Observation.BLOCKED) return err(Failure.START_BLOCKED);
        if (connectedNetwork.test(start)) return ok(List.of(start));
        var admission = budget.reserve(SCRATCH_BYTES);
        if (admission.isErr()) return err(Failure.MEMORY_REFUSED);
        var reservation = admission.ok().toOptional().orElseThrow();
        try {
            int[] parents = new int[MAX_CELLS];
            int[] queue = new int[MAX_CELLS];
            Arrays.fill(parents, UNVISITED);
            parents[CENTER] = CENTER;
            queue[0] = CENTER;
            int head = 0;
            int tail = 1;
            int length = 1;
            boolean incomplete = false;
            while (head < tail && length < ShelterSitePreparation.MAX_PATH_CELLS) {
                int layerEnd = tail;
                length++;
                while (head < layerEnd) {
                    int current = queue[head++];
                    for (int d = 0; d < DX.length; d++) {
                        int x = current % SIDE + DX[d];
                        int z = current / SIDE + DZ[d];
                        if (x < 0 || x >= SIDE || z < 0 || z >= SIDE) continue;
                        int index = z * SIDE + x;
                        if (parents[index] != UNVISITED) continue;
                        long wx = (long) start.x() + x - RADIUS;
                        long wz = (long) start.z() + z - RADIUS;
                        if (wx < plot.min().x() || wx > plot.max().x()
                                || wz < plot.min().z() || wz > plot.max().z()) continue;
                        var point = new BlockPoint((int) wx, start.y(), (int) wz);
                        if (excluded.contains(point)) continue;
                        var observed = requireNonNull(reader.read(point));
                        if (observed == Observation.UNAVAILABLE) incomplete = true;
                        if (observed == Observation.UNAVAILABLE || observed == Observation.BLOCKED) {
                            parents[index] = REJECTED;
                            continue;
                        }
                        parents[index] = current;
                        if (connectedNetwork.test(point)) return ok(reconstruct(start, parents, index));
                        queue[tail++] = index;
                    }
                }
            }
            return err(incomplete ? Failure.INCOMPLETE : Failure.NO_ROUTE);
        } finally {
            reservation.close();
        }
    }

    private static List<BlockPoint> reconstruct(BlockPoint start, int[] parents, int index) {
        var path = new ArrayList<BlockPoint>(ShelterSitePreparation.MAX_PATH_CELLS);
        while (index != CENTER) {
            path.add(new BlockPoint((int) ((long) start.x() + index % SIDE - RADIUS),
                    start.y(), (int) ((long) start.z() + index / SIDE - RADIUS)));
            index = parents[index];
        }
        path.add(start);
        return List.copyOf(path.reversed());
    }
}
