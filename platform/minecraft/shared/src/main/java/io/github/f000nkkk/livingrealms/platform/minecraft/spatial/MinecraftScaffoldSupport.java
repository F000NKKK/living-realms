package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Cold work-stand check. A cached scaffold distance alone can survive the removal of its anchor. */
final class MinecraftScaffoldSupport {
    private static final int MAX_STATE_READS = 128;

    @FunctionalInterface
    interface LoadedState {
        /** Borrowed position; null means that the cell is not available without loading. */
        BlockState read(BlockPos position);
    }

    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private final LoadedState states;
    private int remaining;

    MinecraftScaffoldSupport(LoadedState states) {
        this.states = java.util.Objects.requireNonNull(states);
    }

    boolean confirmed(int x, int y, int z, BlockState scaffold) {
        if (!MinecraftCitizenSpawnProbe.isUsableScaffolding(scaffold)) return false;
        remaining = MAX_STATE_READS;
        return connected(x, y, z, scaffold);
    }

    /**
     * Resolve the exact dry state for a free target from the loaded snapshot.
     * Cached distances select a candidate, but cannot prove a supporting
     * anchor (including between a block change and the next vanilla tick).
     * This never writes the world or claims ownership of an existing block.
     */
    BlockState dryPlacement(int x, int y, int z, ScaffoldingBlock block) {
        var target = states.read(cursor.set(x, y, z));
        if (target == null || !MinecraftCitizenSpawnProbe.isClear(target.getBlock())
                || y == Integer.MIN_VALUE) return null;
        var below = states.read(cursor.set(x, y - 1, z));
        if (below == null) return null;
        int distance = ScaffoldingBlock.STABILITY_MAX_DISTANCE;
        boolean column = below.is(block);
        if (column) {
            distance = below.getValue(ScaffoldingBlock.DISTANCE);
        } else if (!below.getBlock().hasDynamicShape()
                && below.isFaceSturdy(EmptyBlockGetter.INSTANCE, cursor.set(x, y - 1, z), Direction.UP)) {
            distance = 0;
        }
        for (var side : Direction.Plane.HORIZONTAL) {
            if (distance <= 1) break;
            long nx = (long) x + side.getStepX(), nz = (long) z + side.getStepZ();
            if (nx < Integer.MIN_VALUE || nx > Integer.MAX_VALUE
                    || nz < Integer.MIN_VALUE || nz > Integer.MAX_VALUE) continue;
            var adjacent = states.read(cursor.set((int) nx, y, (int) nz));
            if (adjacent != null && adjacent.is(block)) {
                distance = Math.min(distance, adjacent.getValue(ScaffoldingBlock.DISTANCE) + 1);
            }
        }
        if (distance == ScaffoldingBlock.STABILITY_MAX_DISTANCE) return null;
        var placed = block.defaultBlockState().setValue(ScaffoldingBlock.DISTANCE, distance)
                .setValue(ScaffoldingBlock.BOTTOM, distance > 0 && !column)
                .setValue(ScaffoldingBlock.WATERLOGGED, false);
        return confirmed(x, y, z, placed) ? placed : null;
    }

    private boolean connected(int x, int y, int z, BlockState scaffold) {
        int distance = scaffold.getValue(ScaffoldingBlock.DISTANCE);
        if (y == Integer.MIN_VALUE) return false;
        var below = read(x, y - 1, z);
        if (sameFamily(below, scaffold)) {
            if (below.getValue(ScaffoldingBlock.DISTANCE) == distance && connected(x, y - 1, z, below)) return true;
        } else if (distance == 0 && below != null && !below.getBlock().hasDynamicShape()
                && below.isFaceSturdy(EmptyBlockGetter.INSTANCE, cursor.set(x, y - 1, z), Direction.UP)) {
            return true;
        }
        if (distance == 0) return false;
        for (var side : Direction.Plane.HORIZONTAL) {
            if (remaining == 0) break;
            long nextX = (long) x + side.getStepX(), nextZ = (long) z + side.getStepZ();
            if (nextX < Integer.MIN_VALUE || nextX > Integer.MAX_VALUE
                    || nextZ < Integer.MIN_VALUE || nextZ > Integer.MAX_VALUE) continue;
            int nx = (int) nextX, nz = (int) nextZ;
            var adjacent = read(nx, y, nz);
            if (sameFamily(adjacent, scaffold) && adjacent.getValue(ScaffoldingBlock.DISTANCE) == distance - 1
                    && connected(nx, y, nz, adjacent)) return true;
        }
        return false;
    }

    private BlockState read(int x, int y, int z) {
        if (remaining == 0) return null;
        remaining--;
        return states.read(cursor.set(x, y, z));
    }

    private static boolean sameFamily(BlockState candidate, BlockState scaffold) {
        // Vanilla support propagates through waterlogged pieces too; only the work deck must be dry.
        return candidate != null && candidate.getBlock() == scaffold.getBlock();
    }
}
