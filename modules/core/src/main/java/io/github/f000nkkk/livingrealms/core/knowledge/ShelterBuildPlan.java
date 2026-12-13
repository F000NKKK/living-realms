package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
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
    private static final long SCRATCH_PER_CELL = 192L;
    public static final long SCRATCH_BYTES = SCRATCH_PER_CELL * ShelterPlan.MAX_SIDE * ShelterPlan.MAX_SIDE
            * (ShelterPlan.MAX_WALL_HEIGHT + 2);

    public enum Failure { INVALID_INPUT, MEMORY_REFUSED, CLEARANCE_UNVERIFIED, NO_SCHEDULE, SEARCH_LIMIT }

    /** Stable geometry indices; this order must not replace the cursor in existing archives. */
    public record Placement(int cellIndex, BlockPoint stance) {}

    /** A complete local proposal, not a journal entry, reservation or permission to write. */
    public record Section(Cuboid cube, BlockPoint refuge, List<Placement> order) {
        public Section {
            order = List.copyOf(order);
        }
    }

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
     * Each new approach begins at the preceding work stance; the refuge remains
     * reachable after each placement but is not a mandatory trip between cells.
     * Do not fetch live chunks or retain mutable host state. Unknown paths are not approved.
     */
    public interface Checks {
        boolean clear(BlockPoint cell);

        /** Candidate stances ordered by verified approach cost from the current worker position. */
        List<BlockPoint> reachableStands(BlockPoint from, MaterializedShelter.Cell cell, Overlay before);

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
        return search(blueprint, refuge, refuge, attemptLimit, budget, checks, priority);
    }

    static Result<List<Placement>, Failure> search(MaterializedShelter blueprint, BlockPoint start, BlockPoint refuge,
            int attemptLimit, MemoryBudget budget, Checks checks, ToIntFunction<MaterializedShelter.Cell> priority) {
        requireNonNull(blueprint);
        requireNonNull(start);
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
            return find(blueprint, IndexWindow.of(blueprint.bounds(), blueprint.bounds()), start, refuge, attemptLimit, checks, priority);
        } finally {
            scratch.close();
        }
    }

    /**
     * Rehearse one axis-aligned N × N × N cube, using only its canonical slice of the blueprint.
     * Cells outside the blueprint are not tasks. Installed neighboring work and unchanged
     * scaffold supports must be in the trusted detached terrain, not assumed by this search.
     * A partial, timed-out or blocked cube never returns an executable prefix.
     */
    public static Result<Section, Failure> searchSection(MaterializedShelter blueprint, Cuboid cube,
            BlockPoint refuge, int attemptLimit, MemoryBudget budget, Checks checks) {
        requireNonNull(blueprint);
        requireNonNull(cube);
        requireNonNull(refuge);
        requireNonNull(budget);
        requireNonNull(checks);
        if (!sectionFits(blueprint, cube, refuge, attemptLimit)) return err(Failure.INVALID_INPUT);
        var bounds = blueprint.bounds();
        var window = IndexWindow.of(bounds, intersect(cube, bounds));
        // All large scratch is proportional to the active cube, not the whole build.
        // BitSet may still address the canonical full-plan indices.
        long bytes = SCRATCH_PER_CELL * window.count() + ((long) blueprint.cellCount() + 63) / 64 * Long.BYTES;
        var admission = budget.reserve(bytes);
        if (admission.isErr()) return err(Failure.MEMORY_REFUSED);
        try (var scratch = admission.ok().toOptional().orElseThrow()) {
            return find(blueprint, window, refuge, refuge, attemptLimit, checks, cell -> 0)
                    .map(order -> new Section(cube, refuge, order));
        }
    }

    static boolean sectionFits(MaterializedShelter blueprint, Cuboid cube, BlockPoint refuge, int attemptLimit) {
        var min = cube.min();
        var max = cube.max();
        long side = (long) max.x() - min.x() + 1;
        if (side > ShelterPlan.MAX_SIDE || (long) max.y() - min.y() + 1 != side
                || (long) max.z() - min.z() + 1 != side
                || attemptLimit <= 0 || attemptLimit > MAX_ATTEMPTS || refuge.y() == Integer.MAX_VALUE) return false;
        var head = new BlockPoint(refuge.x(), refuge.y() + 1, refuge.z());
        var bounds = blueprint.bounds();
        return !cube.contains(refuge) && !cube.contains(head) && !futureSolid(blueprint, bounds, refuge)
                && !futureSolid(blueprint, bounds, head) && intersect(cube, bounds) != null;
    }

    private static boolean futureSolid(MaterializedShelter blueprint, Cuboid bounds, BlockPoint point) {
        if (!bounds.contains(point)) return false;
        int index = IndexWindow.of(bounds, new Cuboid(point, point)).index(0);
        return blueprint.cellAt(index).block().isSome();
    }

    private static Cuboid intersect(Cuboid a, Cuboid b) {
        var min = new BlockPoint(Math.max(a.min().x(), b.min().x()), Math.max(a.min().y(), b.min().y()),
                Math.max(a.min().z(), b.min().z()));
        var max = new BlockPoint(Math.min(a.max().x(), b.max().x()), Math.min(a.max().y(), b.max().y()),
                Math.min(a.max().z(), b.max().z()));
        return min.x() <= max.x() && min.y() <= max.y() && min.z() <= max.z() ? new Cuboid(min, max) : null;
    }

    /** Direct canonical indexing: calculating one cube does not iterate the others. */
    private record IndexWindow(int offset, int width, int depth, int strideZ, int strideY, int count) {
        static IndexWindow of(Cuboid footprint, Cuboid volume) {
            int strideZ = footprint.max().x() - footprint.min().x() + 1;
            int strideY = strideZ * (footprint.max().z() - footprint.min().z() + 1);
            int width = volume.max().x() - volume.min().x() + 1;
            int depth = volume.max().z() - volume.min().z() + 1;
            var min = volume.min();
            var origin = footprint.min();
            int offset = (min.y() - origin.y()) * strideY + (min.z() - origin.z()) * strideZ + min.x() - origin.x();
            return new IndexWindow(offset, width, depth, strideZ, strideY,
                    width * depth * (volume.max().y() - min.y() + 1));
        }

        int index(int ordinal) {
            int slice = ordinal / width;
            return offset + ordinal % width + slice % depth * strideZ + slice / depth * strideY;
        }
    }

    private static Result<List<Placement>, Failure> find(MaterializedShelter blueprint, IndexWindow window,
            BlockPoint start, BlockPoint refuge, int attemptLimit, Checks checks, ToIntFunction<MaterializedShelter.Cell> priority) {
        var solids = new ArrayList<Integer>();
        var indexed = new HashMap<BlockPoint, Integer>();
        for (int ordinal = 0; ordinal < window.count(); ordinal++) {
            int index = window.index(ordinal);
            var cell = blueprint.cellAt(index);
            // A permanent target must also be initially clear and approved.
            // Do not defer this to the first successful approach or let a
            // late obstruction turn an otherwise valid schedule into work.
            if (!checks.clear(cell.point())) return err(Failure.CLEARANCE_UNVERIFIED);
            if (cell.block().isSome()) {
                indexed.put(cell.point(), index);
                solids.add(index);
            }
        }
        solids.sort(Comparator.comparingInt(index -> priority.applyAsInt(blueprint.cellAt(index))));
        var indices = Map.copyOf(indexed);
        var placed = new BitSet(blueprint.cellCount());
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
            var worker = order.isEmpty() ? start : order.getLast().stance();
            var candidates = checks.reachableStands(worker, cell, before);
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
