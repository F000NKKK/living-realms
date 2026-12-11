package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.List;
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

    public enum Sample { UNKNOWN, OPEN, SOLID_SUPPORT, OBSTRUCTION }
    public static final int MAX_TEMPORARY_SUPPORTS = 16;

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
        requireNonNull(supports);
        requireNonNull(blueprint);
        requireNonNull(site);
        requireNonNull(refuge);
        requireNonNull(budget);
        requireNonNull(fullSolid);
        requireNonNull(terrain);
        long width = (long) site.max().x() - site.min().x() + 1;
        long depth = (long) site.max().z() - site.min().z() + 1;
        long height = (long) site.max().y() - site.min().y() + 1;
        if (width > MAX_XZ || depth > MAX_XZ || height > MAX_Y
                || !site.contains(blueprint.bounds().min()) || !site.contains(blueprint.bounds().max())
                || !site.contains(refuge) || blueprint.bounds().contains(refuge)
                || refuge.y() <= site.min().y() || refuge.y() >= site.max().y()
                || attempts <= 0 || attempts > ShelterBuildPlan.MAX_ATTEMPTS
                || blueprint.blockCounts().stream().anyMatch(block -> !fullSolid.test(block.block()))
                || supports.size() > MAX_TEMPORARY_SUPPORTS || availableSupports < 0
                || availableSupports > MAX_TEMPORARY_SUPPORTS) {
            return err(ShelterBuildPlan.Failure.INVALID_INPUT);
        }
        // One byte per site sample, plus the single reusable connected-component scratch.
        var reservation = budget.reserve(width * depth * (height + 5));
        if (reservation.isErr()) return err(ShelterBuildPlan.Failure.MEMORY_REFUSED);
        var scratch = reservation.ok().toOptional().orElseThrow();
        try {
            var grid = new Grid(site, (int) width, (int) depth, (int) height, refuge, terrain);
            if (!grid.safe(null, refuge)) return err(ShelterBuildPlan.Failure.INVALID_INPUT);
            // Keep lower walls open while the roof is still being reached. Floor
            // first means known solid cells can support later same-level stances.
            var ordinary = search(blueprint, refuge, attempts, budget, grid, List.of());
            if (ordinary.isOk()) return ordinary.map(order -> new Schedule(List.of(), order, List.of()));
            var refusal = ordinary.err().toOptional().orElseThrow();
            if (refusal != ShelterBuildPlan.Failure.NO_SCHEDULE && refusal != ShelterBuildPlan.Failure.SEARCH_LIMIT) {
                return err(refusal);
            }
            if (supports.isEmpty() || supports.size() > availableSupports) return err(refusal);
            var install = new ArrayList<SupportAction>();
            for (var point : supports) {
                requireNonNull(point);
                if (blueprint.bounds().contains(point) || point.y() != refuge.y() - 1 || !grid.clear(point)) {
                    return err(ShelterBuildPlan.Failure.INVALID_INPUT);
                }
                var stances = grid.stances(point, null);
                if (stances.isEmpty()) return err(ShelterBuildPlan.Failure.NO_SCHEDULE);
                grid.set(point, Sample.SOLID_SUPPORT);
                install.add(new SupportAction(point, stances.getFirst()));
            }
            var planned = search(blueprint, refuge, attempts, budget, grid, supports);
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
                        if (grid.seen[grid.horizontal(stance)]) {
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

    private static Result<List<ShelterBuildPlan.Placement>, ShelterBuildPlan.Failure> search(
            MaterializedShelter blueprint, BlockPoint refuge, int attempts, MemoryBudget budget, Grid grid,
            List<BlockPoint> supports) {
        return ShelterBuildPlan.search(blueprint, refuge, attempts, budget, grid,
                cell -> switch (cell.role()) {
                    case FLOOR -> 0;
                    case ROOF -> 1;
                    // Closing a body column next to a temporary walkway can
                    // disconnect the entire far side, even when the closure
                    // itself can be placed safely from the near side.
                    case WALL -> closesWalkway(cell.point(), refuge.y(), supports) ? 3 : 2;
                    default -> 2;
                });
    }

    private static boolean closesWalkway(BlockPoint wall, int walkingY, List<BlockPoint> supports) {
        long offset = (long) wall.y() - walkingY;
        if (offset < 0 || offset > 1) return false;
        return supports.stream().anyMatch(support ->
                Math.abs((long) wall.x() - support.x()) + Math.abs((long) wall.z() - support.z()) == 1);
    }

    private static final class Grid implements ShelterBuildPlan.Checks {
        private final Cuboid site;
        private final int width;
        private final int depth;
        private final BlockPoint refuge;
        private final byte[] blocks;
        private final int[] queue;
        private final boolean[] seen;

        Grid(Cuboid site, int width, int depth, int height, BlockPoint refuge, Reader terrain) {
            this.site = site;
            this.width = width;
            this.depth = depth;
            this.refuge = refuge;
            blocks = new byte[width * depth * height];
            queue = new int[width * depth];
            seen = new boolean[width * depth];
            for (int i = 0; i < blocks.length; i++) {
                var point = point(i % (width * depth), site.min().y() + i / (width * depth));
                blocks[i] = (byte) requireNonNull(terrain.read(point)).ordinal();
            }
        }

        @Override public boolean clear(BlockPoint point) { return is(point, Sample.OPEN); }

        @Override
        public List<BlockPoint> reachableStands(BlockPoint start, MaterializedShelter.Cell cell,
                ShelterBuildPlan.Overlay before) {
            return stances(cell.point(), before);
        }

        private List<BlockPoint> stances(BlockPoint target, ShelterBuildPlan.Overlay before) {
            int reached = component(before);
            var result = new ArrayList<BlockPoint>();
            for (int i = 0; i < reached; i++) {
                var stance = point(queue[i], refuge.y());
                long distance = Math.abs((long) stance.x() - target.x())
                        + Math.abs((long) stance.y() - target.y()) + Math.abs((long) stance.z() - target.z());
                if (distance <= ShelterConstructionOrder.MAX_REACH && access(before, stance, target)) {
                    result.add(stance);
                }
            }
            return result;
        }

        @Override
        public boolean canReturn(BlockPoint stand, BlockPoint exit, ShelterBuildPlan.Overlay after) {
            return component(after) > 0 && seen[horizontal(stand)];
        }

        private int component(ShelterBuildPlan.Overlay overlay) {
            java.util.Arrays.fill(seen, false);
            if (!safe(overlay, refuge)) return 0;
            int first = horizontal(refuge);
            seen[first] = true;
            queue[0] = first;
            int tail = 1;
            for (int i = 0; i < tail; i++) {
                int x = queue[i] % width;
                int z = queue[i] / width;
                for (int direction = 0; direction < DX.length; direction++) {
                    int nx = x + DX[direction];
                    int nz = z + DZ[direction];
                    if (nx < 0 || nx >= width || nz < 0 || nz >= depth) continue;
                    int next = nz * width + nx;
                    if (!seen[next] && safe(overlay, point(next, refuge.y()))) {
                        seen[next] = true;
                        queue[tail++] = next;
                    }
                }
            }
            return tail;
        }

        private boolean safe(ShelterBuildPlan.Overlay overlay, BlockPoint feet) {
            var below = new BlockPoint(feet.x(), feet.y() - 1, feet.z());
            var head = new BlockPoint(feet.x(), feet.y() + 1, feet.z());
            return (is(below, Sample.SOLID_SUPPORT) || staged(overlay, below))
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
            return site.contains(p) && blocks[(p.y() - site.min().y()) * (width * depth)
                    + horizontal(p)] == state.ordinal();
        }

        private void set(BlockPoint p, Sample state) {
            blocks[(p.y() - site.min().y()) * (width * depth) + horizontal(p)] = (byte) state.ordinal();
        }

        private int horizontal(BlockPoint p) {
            return (p.z() - site.min().z()) * width + (p.x() - site.min().x());
        }

        private BlockPoint point(int index, int y) {
            return new BlockPoint(site.min().x() + index % width, y, site.min().z() + index / width);
        }
    }
}
