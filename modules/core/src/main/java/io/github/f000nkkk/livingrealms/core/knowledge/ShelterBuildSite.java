package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** One detached bounded site, with no simulation writes and no world reads during the search. */
public final class ShelterBuildSite {
    private static final int MAX_XZ = ShelterPlan.MAX_SIDE + 6;
    private static final int MAX_Y = ShelterPlan.MAX_WALL_HEIGHT + 4;
    private static final int[] DX = {1, -1, 0, 0};
    private static final int[] DZ = {0, 0, 1, -1};

    public enum Sample {
        UNKNOWN, OPEN, SOLID_SUPPORT, OBSTRUCTION,
        /** Verified top support only: neither an open shaft nor a replaceable block. */
        EXISTING_DECK
    }
    private static final int SCAFFOLD_UNSUPPORTED = 7;
    public static final int MAX_TEMPORARY_SUPPORTS = 16;
    public static final int MAX_SUPPORT_PROBES_PER_ROUND = 64;

    /** One temporary support action, with a working stance at the refuge walking level. */
    public record SupportAction(BlockPoint point, BlockPoint stance) {}

    /** Complete detached sequence: install, build, remove. No executable partial prefix. */
    public record Schedule(List<SupportAction> install, List<ShelterBuildPlan.Placement> permanent,
            List<SupportAction> remove) {
        public Schedule {
            install = List.copyOf(install);
            permanent = List.copyOf(permanent);
            remove = List.copyOf(remove);
        }
    }
    @FunctionalInterface
    public interface Reader {
        /** Return UNKNOWN for unloaded, unauthorized, or unverified coordinates. */
        Sample read(BlockPoint point);
    }

    private ShelterBuildSite() {}

    /**
     * Capture every allowed cell once, then plan known full solid materials.
     * Flat cardinal movement only; tall, unknown and partial shapes are not treated as walkable.
     * Staged solid blocks can support later work, but all body cells must remain open.
     */
    public static Result<List<ShelterBuildPlan.Placement>, ShelterBuildPlan.Failure> plan(
            MaterializedShelter blueprint, Cuboid site, BlockPoint refuge, int attempts,
            MemoryBudget budget, Predicate<NamespacedId> fullSolid, Reader terrain) {
        return planWithSupports(blueprint, site, refuge, attempts, budget, fullSolid, terrain,
                List.of(), 0).map(Schedule::permanent);
    }

    /**
     * Search one cubic work section and its local access halo, using only
     * an already detached terrain view. An existing deck may support a
     * stance, but no scaffold, footing or cross-section dependency is invented.
     */
    public static Result<ShelterBuildPlan.Section, ShelterBuildPlan.Failure> planSection(
            MaterializedShelter blueprint, Cuboid cube, Cuboid halo, BlockPoint refuge, int attempts,
            MemoryBudget budget, Predicate<NamespacedId> fullSolid, Reader terrain) {
        int cells = sectionVolume(blueprint, cube, halo, refuge, attempts);
        if (cells == 0 || blueprint.blockCounts().stream().anyMatch(block -> !fullSolid.test(block.block()))) {
            return err(ShelterBuildPlan.Failure.INVALID_INPUT);
        }
        int width = halo.max().x() - halo.min().x() + 1;
        int depth = halo.max().z() - halo.min().z() + 1;
        int height = halo.max().y() - halo.min().y() + 1;
        // Same stepped grid and LRMS accounting as the whole-site planner.
        var admitted = budget.reserve((long) cells * 6).ok().toOptional();
        if (admitted.isEmpty()) return err(ShelterBuildPlan.Failure.MEMORY_REFUSED);
        try (var scratch = admitted.orElseThrow()) {
            var grid = new Grid(halo, width, depth, height, refuge, terrain, true, false);
            if (!grid.safe(null, refuge)) return err(ShelterBuildPlan.Failure.INVALID_INPUT);
            return ShelterBuildPlan.searchSection(blueprint, cube, refuge, attempts, budget, grid);
        }
    }

    static int sectionVolume(MaterializedShelter blueprint, Cuboid cube, Cuboid halo, BlockPoint refuge, int attempts) {
        long width = (long) halo.max().x() - halo.min().x() + 1;
        long depth = (long) halo.max().z() - halo.min().z() + 1;
        long height = (long) halo.max().y() - halo.min().y() + 1;
        if (width > MAX_XZ || depth > MAX_XZ || height > MAX_Y
                || !halo.contains(cube.min()) || !halo.contains(cube.max()) || !halo.contains(refuge)
                || refuge.y() <= halo.min().y() || refuge.y() >= halo.max().y()
                || !ShelterBuildPlan.sectionFits(blueprint, cube, refuge, attempts)) return 0;
        return (int) (width * depth * height);
    }

    /**
     * Try the no-support schedule first. Only after a bounded search refusal
     * evaluate a host-ordered list of temporary full-cube walkway supports.
     * Each must be an authorized initially open cell outside the blueprint,
     * one below the refuge walking plane, with a separate material allowance.
     * The same detached grid models installation and reverse cleanup; it is
     * discarded on any refusal. Neither branch writes to the actual world.
     */
    public static Result<Schedule, ShelterBuildPlan.Failure> planWithSupports(
            MaterializedShelter blueprint, Cuboid site, BlockPoint refuge, int attempts,
            MemoryBudget budget, Predicate<NamespacedId> fullSolid, Reader terrain,
            List<BlockPoint> supports, int availableSupports) {
        return planInternal(blueprint, site, refuge, attempts, budget, fullSolid, terrain,
                supports, availableSupports, false, false, false);
    }

    /** Diagnostic full-cube stair model. Each step changes one horizontal
     * coordinate and at most one elevation; no climbing or falling edges.
     * The same route component verifies every approach and return. */
    public static Result<Schedule, ShelterBuildPlan.Failure> planWithSteppedSupports(
            MaterializedShelter blueprint, Cuboid site, BlockPoint refuge, int attempts,
            MemoryBudget budget, Predicate<NamespacedId> fullSolid, Reader terrain,
            List<BlockPoint> supports, int availableSupports) {
        return planInternal(blueprint, site, refuge, attempts, budget, fullSolid, terrain,
                supports, availableSupports, true, false, false);
    }

    /**
     * Cold bounded automatic fallback. Prefer no temporary blocks, then greedily
     * extend the reachable component by one authorized temporary cube at a time.
     * Each round checks at most MAX_SUPPORT_PROBES_PER_ROUND eligible candidates;
     * this is a heuristic, not a proof of a minimum or of impossibility.
     */
    public static Result<Schedule, ShelterBuildPlan.Failure> planAutomatically(
            MaterializedShelter blueprint, Cuboid site, BlockPoint refuge, int attempts,
            MemoryBudget budget, Predicate<NamespacedId> fullSolid, Reader terrain,
            int availableSupports, boolean stepped) {
        return planInternal(blueprint, site, refuge, attempts, budget, fullSolid, terrain,
                List.of(), availableSupports, stepped, true, false);
    }

    /**
     * Predict access using only scaffolds stable when installed in order.
     * Each new chain starts on a sampled full support, or extends a planned
     * scaffold vertically or sideways by at most six unsupported cells.
     * Existing decks can be walked on, but are never assumed to anchor a
     * new chain (their family and full dependency graph are not sampled).
     */
    public static Result<Schedule, ShelterBuildPlan.Failure> planWithScaffolding(
            MaterializedShelter blueprint, Cuboid site, BlockPoint refuge, int attempts,
            MemoryBudget budget, Predicate<NamespacedId> fullSolid, Reader terrain, int availableSupports) {
        return planInternal(blueprint, site, refuge, attempts, budget, fullSolid, terrain,
                List.of(), availableSupports, true, true, true);
    }

    /** Same flat-first algorithm; a worker may stop between bounded graph traversals. */
    static Result<Schedule, ShelterBuildPlan.Failure> planDetached(
            MaterializedShelter blueprint, Cuboid site, BlockPoint refuge, int attempts,
            MemoryBudget budget, Reader terrain, int availableSupports, Runnable checkpoint) {
        var flat = planInternal(blueprint, site, refuge, attempts, budget, material -> true, terrain,
                List.of(), 0, false, false, false, checkpoint);
        return flat.isOk() ? flat : planInternal(blueprint, site, refuge, attempts, budget, material -> true, terrain,
                List.of(), availableSupports, true, true, true, checkpoint);
    }

    static int wholeVolume(MaterializedShelter blueprint, Cuboid site, BlockPoint refuge, int attempts,
            int availableSupports) {
        long width = (long) site.max().x() - site.min().x() + 1;
        long depth = (long) site.max().z() - site.min().z() + 1;
        long height = (long) site.max().y() - site.min().y() + 1;
        if (width > MAX_XZ || depth > MAX_XZ || height > MAX_Y
                || !site.contains(blueprint.bounds().min()) || !site.contains(blueprint.bounds().max())
                || !site.contains(refuge) || blueprint.bounds().contains(refuge)
                || refuge.y() <= site.min().y() || refuge.y() >= site.max().y()
                || attempts <= 0 || attempts > ShelterBuildPlan.MAX_ATTEMPTS || availableSupports < 0
                || availableSupports > MAX_TEMPORARY_SUPPORTS) return 0;
        return (int) (width * depth * height);
    }

    private static Result<Schedule, ShelterBuildPlan.Failure> planInternal(
            MaterializedShelter blueprint, Cuboid site, BlockPoint refuge, int attempts,
            MemoryBudget budget, Predicate<NamespacedId> fullSolid, Reader terrain,
            List<BlockPoint> supports, int availableSupports, boolean stepped, boolean automatic, boolean scaffold) {
        return planInternal(blueprint, site, refuge, attempts, budget, fullSolid, terrain,
                supports, availableSupports, stepped, automatic, scaffold, () -> {});
    }

    private static Result<Schedule, ShelterBuildPlan.Failure> planInternal(
            MaterializedShelter blueprint, Cuboid site, BlockPoint refuge, int attempts,
            MemoryBudget budget, Predicate<NamespacedId> fullSolid, Reader terrain,
            List<BlockPoint> supports, int availableSupports, boolean stepped, boolean automatic, boolean scaffold,
            Runnable checkpoint) {
        requireNonNull(supports);
        requireNonNull(blueprint);
        requireNonNull(site);
        requireNonNull(refuge);
        requireNonNull(budget);
        requireNonNull(fullSolid);
        requireNonNull(terrain);
        if (wholeVolume(blueprint, site, refuge, attempts, availableSupports) == 0
                || blueprint.blockCounts().stream().anyMatch(block -> !fullSolid.test(block.block()))
                || supports.size() > MAX_TEMPORARY_SUPPORTS) return err(ShelterBuildPlan.Failure.INVALID_INPUT);
        checkpoint.run();
        int width = site.max().x() - site.min().x() + 1;
        int depth = site.max().z() - site.min().z() + 1;
        int height = site.max().y() - site.min().y() + 1;
        // Sample bytes, component queue/marks/distances, and immutable marks during automatic trials.
        int routeBytes = automatic && availableSupports > 0 ? 10 : 9;
        var reservation = budget.reserve((long) width * depth * (height + routeBytes * (stepped ? height : 1)));
        if (reservation.isErr()) return err(ShelterBuildPlan.Failure.MEMORY_REFUSED);
        var scratch = reservation.ok().toOptional().orElseThrow();
        try {
            var grid = new Grid(site, width, depth, height, refuge, terrain, stepped, scaffold, checkpoint);
            if (!grid.safe(null, refuge)) return err(ShelterBuildPlan.Failure.INVALID_INPUT);
            // Keep lower walls open while the roof is still being reached. Floor
            // first means known solid cells can support later same-level stances.
            var ordinary = search(blueprint, refuge, attempts, budget, grid, List.of());
            if (ordinary.isOk()) return ordinary.map(order -> new Schedule(List.of(), order, List.of()));
            var refusal = ordinary.err().toOptional().orElseThrow();
            if (refusal != ShelterBuildPlan.Failure.NO_SCHEDULE && refusal != ShelterBuildPlan.Failure.SEARCH_LIMIT) {
                return err(refusal);
            }
            var install = new ArrayList<SupportAction>();
            Result<List<ShelterBuildPlan.Placement>, ShelterBuildPlan.Failure> planned;
            if (automatic) {
                planned = ordinary;
                var baselineMarks = availableSupports == 0 ? null : new boolean[grid.seen.length];
                for (int count = 0; count < availableSupports; count++) {
                    var action = chooseSupport(blueprint, grid, baselineMarks);
                    if (action == null) break;
                    grid.acceptSupport(action.point());
                    install.add(action);
                    grid.installStart = action.stance();
                    planned = search(blueprint, refuge, attempts, budget, grid,
                            install.stream().map(SupportAction::point).toList());
                    if (planned.isOk()) break;
                    var failure = planned.err().toOptional().orElseThrow();
                    if (failure != ShelterBuildPlan.Failure.NO_SCHEDULE
                            && failure != ShelterBuildPlan.Failure.SEARCH_LIMIT) return err(failure);
                }
                // Merely growing reachable volume can spend all temporary
                // blocks on the wrong side of a level plot. Try one bounded
                // perimeter layout rather than increasing the search limit.
                if (planned.isErr() && stepped && availableSupports > 0) {
                    for (var action : install) grid.set(action.point(), Sample.OPEN);
                    grid.scaffoldDistances.clear();
                    install.clear();
                    grid.installStart = refuge;
                    if (stageCornerAccess(blueprint, grid, availableSupports, install)
                            && !install.isEmpty()) {
                        planned = search(blueprint, refuge, attempts, budget, grid,
                                install.stream().map(SupportAction::point).toList());
                    }
                }
            } else {
                if (supports.isEmpty() || supports.size() > availableSupports) return err(refusal);
                for (var point : supports) {
                    requireNonNull(point);
                    if (blueprint.bounds().contains(point) || (!stepped && point.y() != refuge.y() - 1)
                            || !grid.clear(point)) return err(ShelterBuildPlan.Failure.INVALID_INPUT);
                    var action = installSupport(grid, point);
                    if (action == null) return err(ShelterBuildPlan.Failure.NO_SCHEDULE);
                    install.add(action);
                    grid.installStart = action.stance();
                }
                planned = search(blueprint, refuge, attempts, budget, grid, supports);
            }
            if (planned.isErr()) return err(planned.err().toOptional().orElseThrow());
            var permanent = planned.ok().toOptional().orElseThrow();
            for (var placement : permanent) {
                grid.set(blueprint.cellAt(placement.cellIndex()).point(), Sample.SOLID_SUPPORT);
            }
            var remove = new ArrayList<SupportAction>();
            for (var action : install.reversed()) {
                // Reach the support while it is still present. After removing
                // it, the same working stance must remain connected to refuge.
                var candidates = grid.stances(action.point(), null);
                grid.set(action.point(), Sample.OPEN);
                int reached = grid.component(null);
                BlockPoint safe = null;
                if (reached > 0) {
                    for (var stance : candidates) {
                        if (grid.seen[grid.routeIndex(stance)]) {
                            safe = stance;
                            break;
                        }
                    }
                }
                if (safe == null) return err(ShelterBuildPlan.Failure.NO_SCHEDULE);
                remove.add(new SupportAction(action.point(), safe));
            }
            return ok(new Schedule(install, permanent, remove));
        } finally {
            scratch.close();
        }
    }

    /** A one-step working stand outside each corner gives reach to
     * upper wall cells that cannot be reached from natural ground. */
    private static boolean stageCornerAccess(MaterializedShelter blueprint, Grid grid, int allowance,
            List<SupportAction> install) {
        var min = blueprint.bounds().min();
        var max = blueprint.bounds().max();
        for (int dx : new int[]{-1, 1}) {
            int x = dx < 0 ? min.x() : max.x();
            for (int dz : new int[]{-1, 1}) {
                int z = dz < 0 ? min.z() : max.z();
                var side = grid.candidate((long) x + dx, min.y(), z);
                var end = grid.candidate(x, min.y(), (long) z + dz);
                grid.component(null);
                if (grid.reachedTopOf(side) || grid.reachedTopOf(end)) continue;
                if (install.size() == allowance) return false;
                var action = stageCorner(grid, side);
                if (action == null) action = stageCorner(grid, end);
                if (action == null) return false;
                install.add(action);
                grid.installStart = action.stance();
            }
        }
        return true;
    }

    private static SupportAction stageCorner(Grid grid, BlockPoint point) {
        if (point == null || !grid.clear(point) || point.y() <= grid.site.min().y()
                || !grid.is(new BlockPoint(point.x(), point.y() - 1, point.z()), Sample.SOLID_SUPPORT)) {
            return null;
        }
        var action = installSupport(grid, point);
        if (action == null) return null;
        if (grid.reachedTopOf(point)) {
            grid.acceptSupport(point);
            return action;
        }
        grid.set(point, Sample.OPEN);
        return null;
    }

    /** Leaves the private grid unchanged on a refused installation. */
    private static SupportAction installSupport(Grid grid, BlockPoint point) {
        if (!grid.canStageSupport(point)) return null;
        var stances = grid.stances(point, null, grid.installStart);
        if (stances.isEmpty()) return null;
        grid.set(point, Sample.SOLID_SUPPORT);
        grid.component(null);
        for (var stance : stances) {
            if (grid.seen[grid.routeIndex(stance)]) return new SupportAction(point, stance);
        }
        grid.set(point, Sample.OPEN);
        return null;
    }

    private static SupportAction chooseSupport(MaterializedShelter blueprint, Grid grid, boolean[] baselineMarks) {
        int baseline = grid.component(null);
        System.arraycopy(grid.seen, 0, baselineMarks, 0, baselineMarks.length);
        int best = baseline;
        int probes = 0;
        SupportAction selected = null;
        // Stable X-fastest site order is the tie breaker. The volume is already
        // sampled and budgeted; candidates are streamed, not stored.
        for (int i = 0; i < grid.blocks.length && probes < MAX_SUPPORT_PROBES_PER_ROUND; i++) {
            var point = grid.point(i % (grid.width * grid.depth),
                    grid.site.min().y() + i / (grid.width * grid.depth));
            if (blueprint.bounds().contains(point) || (!grid.stepped && point.y() != grid.refuge.y() - 1)
                    || (long) point.y() + 2 > grid.site.max().y() || !grid.clear(point)) continue;
            var feet = new BlockPoint(point.x(), point.y() + 1, point.z());
            var head = new BlockPoint(point.x(), point.y() + 2, point.z());
            if (!grid.clear(feet) || !grid.clear(head) || !grid.canStageSupport(point)
                    || !grid.hasReachableAccess(point, baselineMarks)) continue;
            probes++;
            var action = installSupport(grid, point);
            if (action == null) continue;
            int expanded = grid.component(null);
            if (expanded > best) {
                selected = action;
                best = expanded;
            }
            grid.set(point, Sample.OPEN);
        }
        return selected;
    }

    private static Result<List<ShelterBuildPlan.Placement>, ShelterBuildPlan.Failure> search(
            MaterializedShelter blueprint, BlockPoint refuge, int attempts, MemoryBudget budget, Grid grid,
            List<BlockPoint> supports) {
        java.util.function.ToIntFunction<MaterializedShelter.Cell> safetyPriority = cell -> switch (cell.role()) {
            case FLOOR -> 0;
            case ROOF -> 1;
            // Keep body columns next to a temporary walkway open until last.
            case WALL -> closesWalkway(cell.point(), supports) ? 3 : 2;
            default -> 2;
        };
        var start = grid.installStart;
        var canonical = ShelterBuildPlan.search(blueprint, start, refuge, attempts, budget, grid, safetyPriority);
        if (canonical.isErr() || start.equals(refuge)) return canonical;

        // Only try a second order after finding a complete safe baseline. Keep the
        // same structural priorities. Score equivalent first placements from the
        // last scaffold stance, using the walk graph rather than straight-line distance.
        var scoreMemory = budget.reserve((long) grid.blocks.length * Integer.BYTES).ok().toOptional();
        if (scoreMemory.isEmpty()) return canonical;
        try (var lease = scoreMemory.orElseThrow()) {
            var fromScaffold = grid.component(null, start, null);
            int multiplier = grid.seen.length + 1;
            var scores = new int[grid.blocks.length];
            for (int i = 0; i < blueprint.cellCount(); i++) {
                var cell = blueprint.cellAt(i);
                if (cell.block().isNone()) continue;
                scores[grid.blockIndex(cell.point())] = safetyPriority.applyAsInt(cell) * multiplier
                        + grid.initialApproachDistance(cell.point(), fromScaffold);
            }
            var ranked = ShelterBuildPlan.search(blueprint, start, refuge, attempts, budget, grid,
                    cell -> scores[grid.blockIndex(cell.point())]);
            if (ranked.isErr()) return canonical;
            var original = canonical.ok().toOptional().orElseThrow();
            var alternative = ranked.ok().toOptional().orElseThrow();
            return !alternative.equals(original)
                    && grid.totalMoves(blueprint, alternative, start) < grid.totalMoves(blueprint, original, start)
                    ? ranked : canonical;
        }
    }

    private static boolean closesWalkway(BlockPoint wall, List<BlockPoint> supports) {
        return supports.stream().anyMatch(support -> {
            long offset = (long) wall.y() - support.y();
            return offset >= 1 && offset <= 2
                    && Math.abs((long) wall.x() - support.x()) + Math.abs((long) wall.z() - support.z()) == 1;
        });
    }

    private static final class Grid implements ShelterBuildPlan.Checks {
        private final Cuboid site;
        private final int width;
        private final int depth;
        private final BlockPoint refuge;
        private BlockPoint installStart;
        private final boolean stepped;
        private final boolean scaffold;
        private final Runnable checkpoint;
        // Only accepted supports enter this bounded map; trial and existing
        // decks never confer stability to a new scaffold.
        private final HashMap<BlockPoint, Integer> scaffoldDistances = new HashMap<>();
        private final byte[] blocks;
        private final int[] queue;
        private final int[] distance;
        private final boolean[] seen;

        Grid(Cuboid site, int width, int depth, int height, BlockPoint refuge, Reader terrain, boolean stepped,
                boolean scaffold) {
            this(site, width, depth, height, refuge, terrain, stepped, scaffold, () -> {});
        }

        Grid(Cuboid site, int width, int depth, int height, BlockPoint refuge, Reader terrain, boolean stepped,
                boolean scaffold, Runnable checkpoint) {
            this.checkpoint = checkpoint;
            this.site = site;
            this.width = width;
            this.depth = depth;
            this.refuge = refuge;
            this.installStart = refuge;
            this.stepped = stepped;
            this.scaffold = scaffold;
            blocks = new byte[width * depth * height];
            int routeCells = width * depth * (stepped ? height : 1);
            queue = new int[routeCells];
            distance = new int[routeCells];
            seen = new boolean[routeCells];
            for (int i = 0; i < blocks.length; i++) {
                var point = point(i % (width * depth), site.min().y() + i / (width * depth));
                blocks[i] = (byte) requireNonNull(terrain.read(point)).ordinal();
            }
        }

        private boolean canStageSupport(BlockPoint point) {
            return !scaffold || scaffoldDistance(point) < SCAFFOLD_UNSUPPORTED;
        }

        private void acceptSupport(BlockPoint point) {
            if (scaffold) scaffoldDistances.put(point, scaffoldDistance(point));
            set(point, Sample.SOLID_SUPPORT);
        }

        private int scaffoldDistance(BlockPoint point) {
            int best = SCAFFOLD_UNSUPPORTED;
            long x = point.x(), z = point.z();
            int y = point.y();
            if (y > site.min().y()) {
                var below = new BlockPoint(point.x(), y - 1, point.z());
                Integer vertical = scaffoldDistances.get(below);
                if (vertical != null) best = vertical;
                else if (is(below, Sample.SOLID_SUPPORT)) return 0;
            }
            for (int direction = 0; direction < DX.length && best > 1; direction++) {
                long nx = x + DX[direction], nz = z + DZ[direction];
                if (nx < site.min().x() || nx > site.max().x()
                        || nz < site.min().z() || nz > site.max().z()) continue;
                Integer side = scaffoldDistances.get(new BlockPoint((int) nx, y, (int) nz));
                if (side != null) best = Math.min(best, side + 1);
            }
            return best;
        }

        @Override public boolean clear(BlockPoint point) { return is(point, Sample.OPEN); }

        @Override
        public List<BlockPoint> reachableStands(BlockPoint start, MaterializedShelter.Cell cell,
                ShelterBuildPlan.Overlay before) {
            return stances(cell.point(), before, start);
        }

        private List<BlockPoint> stances(BlockPoint target, ShelterBuildPlan.Overlay before) {
            return stances(target, before, refuge);
        }

        private List<BlockPoint> stances(BlockPoint target, ShelterBuildPlan.Overlay before, BlockPoint from) {
            // The component queue is FIFO. Every edge costs one move, so this
            // enumerates actual route lengths, including detours around solids.
            int reached = component(before, from);
            var result = new ArrayList<BlockPoint>();
            for (int i = 0; i < reached; i++) {
                var stance = routePoint(queue[i]);
                long distance = Math.abs((long) stance.x() - target.x())
                        + Math.abs((long) stance.y() - target.y()) + Math.abs((long) stance.z() - target.z());
                if (distance <= ShelterConstructionOrder.MAX_REACH && access(before, stance, target)) {
                    result.add(stance);
                }
            }
            return result;
        }

        /** Cheap exact prefilter: empty volume outside the reachable work area
         * does not consume any of the bounded component trials. */
        private boolean hasReachableAccess(BlockPoint target, boolean[] baseline) {
            int reach = ShelterConstructionOrder.MAX_REACH;
            for (int dy = -reach; dy <= reach; dy++) {
                long y = (long) target.y() + dy;
                if (y <= site.min().y() || y >= site.max().y() || (!stepped && y != refuge.y())) continue;
                int horizontalReach = reach - Math.abs(dy);
                for (int dx = -horizontalReach; dx <= horizontalReach; dx++) {
                    long x = (long) target.x() + dx;
                    if (x < site.min().x() || x > site.max().x()) continue;
                    int depthReach = horizontalReach - Math.abs(dx);
                    for (int dz = -depthReach; dz <= depthReach; dz++) {
                        long z = (long) target.z() + dz;
                        if (z < site.min().z() || z > site.max().z()) continue;
                        var stance = new BlockPoint((int) x, (int) y, (int) z);
                        if (baseline[routeIndex(stance)] && access(null, stance, target)) return true;
                    }
                }
            }
            return false;
        }

        @Override
        public boolean canReturn(BlockPoint stand, BlockPoint exit, ShelterBuildPlan.Overlay after) {
            return component(after) > 0 && seen[routeIndex(stand)];
        }

        private int component(ShelterBuildPlan.Overlay overlay) {
            return component(overlay, refuge, null);
        }

        private int component(ShelterBuildPlan.Overlay overlay, BlockPoint origin) {
            return component(overlay, origin, null);
        }

        private int component(ShelterBuildPlan.Overlay overlay, BlockPoint origin, BlockPoint goal) {
            checkpoint.run();
            java.util.Arrays.fill(seen, false);
            if (!site.contains(origin) || origin.y() <= site.min().y() || origin.y() >= site.max().y()
                    || (!stepped && origin.y() != refuge.y()) || !safe(overlay, origin)) return 0;
            int first = routeIndex(origin);
            seen[first] = true;
            distance[first] = 0;
            queue[0] = first;
            int tail = 1;
            for (int i = 0; i < tail; i++) {
                int current = queue[i];
                var from = routePoint(current);
                if (goal != null && from.equals(goal)) return tail;
                for (int direction = 0; direction < DX.length; direction++) {
                    long x = (long) from.x() + DX[direction];
                    long z = (long) from.z() + DZ[direction];
                    if (x < site.min().x() || x > site.max().x()
                            || z < site.min().z() || z > site.max().z()) continue;
                    int rise = stepped ? 1 : 0;
                    for (int dy = -rise; dy <= rise; dy++) {
                        long y = (long) from.y() + dy;
                        if (y <= site.min().y() || y >= site.max().y()) continue;
                        var to = new BlockPoint((int) x, (int) y, (int) z);
                        int next = routeIndex(to);
                        if (!seen[next] && safe(overlay, to) && stepClear(overlay, from, to)) {
                            seen[next] = true;
                            distance[next] = distance[current] + 1;
                            queue[tail++] = next;
                        }
                    }
                }
            }
            return tail;
        }

        private int initialApproachDistance(BlockPoint target, int reached) {
            for (int i = 0; i < reached; i++) {
                int index = queue[i];
                var stance = routePoint(index);
                long reach = Math.abs((long) stance.x() - target.x())
                        + Math.abs((long) stance.y() - target.y()) + Math.abs((long) stance.z() - target.z());
                if (reach <= ShelterConstructionOrder.MAX_REACH && access(null, stance, target)) return distance[index];
            }
            return seen.length;
        }

        /** Replay at most two complete schedules, including the final return. */
        private long totalMoves(MaterializedShelter blueprint, List<ShelterBuildPlan.Placement> plan, BlockPoint start) {
            int applied = 0;
            long total = 0;
            var from = start;
            try {
                for (var placement : plan) {
                    var to = placement.stance();
                    if (component(null, from, to) == 0 || !seen[routeIndex(to)]) return Long.MAX_VALUE;
                    total += distance[routeIndex(to)];
                    set(blueprint.cellAt(placement.cellIndex()).point(), Sample.SOLID_SUPPORT);
                    applied++;
                    from = to;
                }
                return component(null, from, refuge) > 0 && seen[routeIndex(refuge)]
                        ? total + distance[routeIndex(refuge)] : Long.MAX_VALUE;
            } finally {
                for (int i = 0; i < applied; i++) {
                    set(blueprint.cellAt(plan.get(i).cellIndex()).point(), Sample.OPEN);
                }
            }
        }

        /** Symmetric conservative swept head clearance on the lower column.
         * The higher column's supporting block may occupy the lower feet level. */
        private boolean stepClear(ShelterBuildPlan.Overlay overlay, BlockPoint from, BlockPoint to) {
            if (from.y() == to.y()) return true;
            var lower = from.y() < to.y() ? from : to;
            return open(overlay, new BlockPoint(lower.x(), lower.y() + 2, lower.z()));
        }

        private int routeIndex(BlockPoint point) {
            return horizontal(point) + (stepped ? (point.y() - site.min().y()) * width * depth : 0);
        }

        private BlockPoint routePoint(int index) {
            return point(index % (width * depth), stepped ? site.min().y() + index / (width * depth) : refuge.y());
        }

        private BlockPoint candidate(long x, int y, long z) {
            if (x < site.min().x() || x > site.max().x()
                    || z < site.min().z() || z > site.max().z()
                    || y < site.min().y() || (long) y + 2 > site.max().y()) return null;
            return new BlockPoint((int) x, y, (int) z);
        }

        /** Call only with fresh component marks for this exact grid state. */
        private boolean reachedTopOf(BlockPoint support) {
            if (support == null || !stepped) return false;
            var feet = new BlockPoint(support.x(), support.y() + 1, support.z());
            return seen[routeIndex(feet)];
        }

        private boolean safe(ShelterBuildPlan.Overlay overlay, BlockPoint feet) {
            var below = new BlockPoint(feet.x(), feet.y() - 1, feet.z());
            var head = new BlockPoint(feet.x(), feet.y() + 1, feet.z());
            return (is(below, Sample.SOLID_SUPPORT) || is(below, Sample.EXISTING_DECK) || staged(overlay, below))
                    && open(overlay, feet) && open(overlay, head);
        }

        private boolean access(ShelterBuildPlan.Overlay overlay, BlockPoint p, BlockPoint target) {
            // The final face may be a solid support during removal. All
            // intermediate cells must still be open. Callers independently
            // authorize the target and its expected state.
            if (p.equals(target)) return true;
            if (!open(overlay, p)) return false;
            int x = Integer.compare(target.x(), p.x());
            int y = Integer.compare(target.y(), p.y());
            int z = Integer.compare(target.z(), p.z());
            // With reach <= 3 at the call site, the monotone face-access check
            // visits a fixed small number of branches; no ray through solid cells.
            return (x != 0 && access(overlay, new BlockPoint(p.x() + x, p.y(), p.z()), target))
                    || (y != 0 && access(overlay, new BlockPoint(p.x(), p.y() + y, p.z()), target))
                    || (z != 0 && access(overlay, new BlockPoint(p.x(), p.y(), p.z() + z), target));
        }

        private boolean open(ShelterBuildPlan.Overlay overlay, BlockPoint p) {
            return clear(p) && !staged(overlay, p);
        }

        private static boolean staged(ShelterBuildPlan.Overlay overlay, BlockPoint point) {
            return overlay != null && overlay.placedAt(point);
        }

        private boolean is(BlockPoint p, Sample state) {
            return site.contains(p) && blocks[blockIndex(p)] == state.ordinal();
        }

        private void set(BlockPoint p, Sample state) {
            blocks[blockIndex(p)] = (byte) state.ordinal();
        }

        private int blockIndex(BlockPoint p) {
            return (p.y() - site.min().y()) * width * depth + horizontal(p);
        }

        private int horizontal(BlockPoint p) {
            return (p.z() - site.min().z()) * width + (p.x() - site.min().x());
        }

        private BlockPoint point(int index, int y) {
            return new BlockPoint(site.min().x() + index % width, y, site.min().z() + index / width);
        }
    }
}
