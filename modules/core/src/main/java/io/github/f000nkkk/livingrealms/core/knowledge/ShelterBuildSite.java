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
import static java.util.Objects.requireNonNull;

/** One detached bounded site, with no simulation writes and no world reads during the search. */
public final class ShelterBuildSite {
    private static final int MAX_XZ = ShelterPlan.MAX_SIDE + 6;
    private static final int MAX_Y = ShelterPlan.MAX_WALL_HEIGHT + 4;
    private static final int[] DX = {1, -1, 0, 0};
    private static final int[] DZ = {0, 0, 1, -1};

    public enum Sample { UNKNOWN, OPEN, SOLID_SUPPORT, OBSTRUCTION }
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
                || blueprint.blockCounts().stream().anyMatch(block -> !fullSolid.test(block.block()))) {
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
            return ShelterBuildPlan.search(blueprint, refuge, attempts, budget, grid,
                    cell -> switch (cell.role()) {
                        case FLOOR -> 0;
                        case ROOF -> 1;
                        default -> 2;
                    });
        } finally {
            scratch.close();
        }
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
            var target = cell.point();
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
            if (!open(overlay, p)) return false;
            if (p.equals(target)) return true;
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

        private int horizontal(BlockPoint p) {
            return (p.z() - site.min().z()) * width + p.x() - site.min().x();
        }

        private BlockPoint point(int index, int y) {
            return new BlockPoint(site.min().x() + index % width, y, site.min().z() + index / width);
        }
    }
}
