package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Read-only, bounded no-scaffold schedule. Not a reservation, journal order or placement permit. */
public final class ShelterBuildPlan {
    public static final int MAX_ATTEMPTS = 16_384;
    // At most the integer Manhattan ball of reach 3: 63 lattice points.
    public static final int MAX_STANDS_PER_CELL = 63;
    public static final long SCRATCH_BYTES = 192L * ShelterPlan.MAX_SIDE * ShelterPlan.MAX_SIDE
            * (ShelterPlan.MAX_WALL_HEIGHT + 2);

    public enum Failure { INVALID_INPUT, MEMORY_REFUSED, CLEARANCE_UNVERIFIED, NO_SCHEDULE, SEARCH_LIMIT }

    /** Stable geometry indices; this order must not replace the cursor in existing archives. */
    public record Placement(int cellIndex, BlockPoint stance) {}

    /** Virtual additions on top of a host-provided consistent initial terrain snapshot. */
    public static final class Overlay {
        private final Map<BlockPoint, Integer> indices;
        private final BitSet placed;

        private Overlay(Map<BlockPoint, Integer> indices, BitSet placed) {
            this.indices = indices;
            this.placed = (BitSet) placed.clone();
        }

        public boolean placedAt(BlockPoint point) {
            var index = indices.get(point);
            return index != null && placed.get(index);
        }
    }

    /**
     * Trusted read-only checks on one detached, authorized terrain and worker snapshot.
     * Each placement is planned from the refuge and returns to it. Do not fetch
     * uncached live chunks or retain scratch state. Unknown paths must not be approved.
     */
    public interface Checks {
        boolean clear(BlockPoint cell);

        /** Deterministically ordered candidate stands with verified approach, support and placement permission. */
        List<BlockPoint> reachableStands(BlockPoint refuge, MaterializedShelter.Cell cell, Overlay before);

        /** Confirm the return with the new solid cell already present in the virtual terrain. */
        boolean canReturn(BlockPoint stance, BlockPoint refuge, Overlay after);
    }

    private ShelterBuildPlan() {}

    public static Result<List<Placement>, Failure> search(MaterializedShelter blueprint, BlockPoint refuge,
            int attemptLimit, MemoryBudget budget, Checks checks) {
        return search(blueprint, refuge, attemptLimit, budget, checks, cell -> 0);
    }

    static Result<List<Placement>, Failure> search(MaterializedShelter blueprint, BlockPoint refuge,
            int attemptLimit, MemoryBudget budget, Checks checks, ToIntFunction<MaterializedShelter.Cell> priority) {
        requireNonNull(blueprint);
        requireNonNull(refuge);
        requireNonNull(budget);
        requireNonNull(checks);
        if (refuge.y() == Integer.MAX_VALUE || blueprint.bounds().contains(refuge)
                || blueprint.bounds().contains(new BlockPoint(refuge.x(), refuge.y() + 1, refuge.z()))
                || attemptLimit <= 0 || attemptLimit > MAX_ATTEMPTS) {
            return err(Failure.INVALID_INPUT);
        }
        var admission = budget.reserve(SCRATCH_BYTES);
        if (admission.isErr()) return err(Failure.MEMORY_REFUSED);
        var scratch = admission.ok().toOptional().orElseThrow();
        try {
            return find(blueprint, refuge, attemptLimit, checks, priority);
        } finally {
            scratch.close();
        }
    }

    private static Result<List<Placement>, Failure> find(MaterializedShelter blueprint, BlockPoint refuge,
            int attemptLimit, Checks checks, ToIntFunction<MaterializedShelter.Cell> priority) {
        int count = blueprint.cellCount();
        var solids = new ArrayList<Integer>();
        var indexed = new HashMap<BlockPoint, Integer>();
        for (int i = 0; i < count; i++) {
            var cell = blueprint.cellAt(i);
            // A permanent target must also be initially clear and approved.
            // Do not defer this to the first successful approach or let a
            // late obstruction turn an otherwise valid schedule into work.
            if (!checks.clear(cell.point())) return err(Failure.CLEARANCE_UNVERIFIED);
            if (cell.block().isSome()) {
                indexed.put(cell.point(), i);
                solids.add(i);
            }
        }
        solids.sort(Comparator.comparingInt(index -> priority.applyAsInt(blueprint.cellAt(index))));
        var indices = Map.copyOf(indexed);
        var placed = new BitSet(count);
        int[] next = new int[solids.size()];
        var order = new ArrayList<Placement>(solids.size());
        int attempts = 0;
        while (order.size() < solids.size()) {
            int depth = order.size();
            if (next[depth] == solids.size()) {
                next[depth] = 0;
                if (order.isEmpty()) return err(Failure.NO_SCHEDULE);
                placed.clear(order.removeLast().cellIndex());
                continue;
            }

            int index = solids.get(next[depth]++);
            if (placed.get(index)) continue;
            if (attempts == attemptLimit) return err(Failure.SEARCH_LIMIT);
            attempts++;
            var cell = blueprint.cellAt(index);
            var before = new Overlay(indices, placed);
            var candidates = checks.reachableStands(refuge, cell, before);
            if (candidates == null || candidates.size() > MAX_STANDS_PER_CELL) return err(Failure.INVALID_INPUT);
            if (candidates.isEmpty()) continue;
            placed.set(index);
            var after = new Overlay(indices, placed);
            for (var stance : candidates) {
                if (stance == null) return err(Failure.INVALID_INPUT);
                if (!usable(stance, cell.point(), after)) continue;
                if (attempts == attemptLimit) return err(Failure.SEARCH_LIMIT);
                attempts++;
                if (checks.canReturn(stance, refuge, after)) {
                    order.add(new Placement(index, stance));
                    break;
                }
            }
            if (order.size() == depth) placed.clear(index);
        }
        return ok(List.copyOf(order));
    }

    private static boolean usable(BlockPoint stance, BlockPoint cell, Overlay after) {
        long distance = Math.abs((long) stance.x() - cell.x())
                + Math.abs((long) stance.y() - cell.y()) + Math.abs((long) stance.z() - cell.z());
        return distance <= ShelterConstructionOrder.MAX_REACH && stance.y() < Integer.MAX_VALUE
                && !after.placedAt(stance)
                && !after.placedAt(new BlockPoint(stance.x(), stance.y() + 1, stance.z()));
    }
}
