package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.function.Function;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Bounded, loaded-only native ray check from the proposed stance to each unplaced cell. */
final class MinecraftVanillaHomeSight {
    private static final int CHUNK_BLOCKS = 16;
    private static final int MAX_READS_PER_RAY = 48;

    private MinecraftVanillaHomeSight() {}

    static MinecraftVanillaHomeFirstPlacement.StanceSight forWorker(ServerLevel level, ServerPlayer player,
            double eyeHeight) {
        return (stance, targets, previous) -> targets.stream().allMatch(target -> visible(stance, target,
                eyeHeight, level.getMinY(), level.getHeight(), pos -> {
                    var point = new BlockPoint(pos.getX(), pos.getY(), pos.getZ());
                    if (previous.contains(point)) return Blocks.BARRIER.defaultBlockState();
                    if (!level.getWorldBorder().isWithinBounds(pos) || !level.mayInteract(player, pos)) return null;
                    var chunk = level.getChunkSource().getChunkNow(Math.floorDiv(pos.getX(), CHUNK_BLOCKS),
                            Math.floorDiv(pos.getZ(), CHUNK_BLOCKS));
                    return chunk == null ? null : chunk.getBlockState(pos);
                }));
    }

    static boolean visible(BlockPoint stance, BlockPoint target, double eyeHeight, int minY, int height,
            Function<BlockPos, BlockState> loaded) {
        if (!Double.isFinite(eyeHeight) || eyeHeight < 0 || eyeHeight > 3) return false;
        var view = new SightView(minY, height, loaded);
        var goal = new BlockPos(target.x(), target.y(), target.z());
        if (!view.getBlockState(goal).isAir()) return false;
        var from = new Vec3(stance.x() + 0.5, stance.y() + eyeHeight, stance.z() + 0.5);
        var to = Vec3.atCenterOf(goal);
        var ray = new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, CollisionContext.empty());
        return view.clip(ray).getType() == HitResult.Type.MISS && view.available;
    }

    private static final class SightView implements BlockGetter {
        private final int minY;
        private final int height;
        private final Function<BlockPos, BlockState> loaded;
        private int remaining = MAX_READS_PER_RAY;
        private boolean available = true;

        private SightView(int minY, int height, Function<BlockPos, BlockState> loaded) {
            this.minY = minY;
            this.height = height;
            this.loaded = loaded;
        }

        @Override public int getHeight() { return height; }
        @Override public int getMinY() { return minY; }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { available = false; return null; }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            if (remaining-- > 0 && !isOutsideBuildHeight(pos)) {
                var state = loaded.apply(pos);
                if (state != null && BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("minecraft")) {
                    return state;
                }
            }
            available = false;
            return Blocks.BARRIER.defaultBlockState();
        }

        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    }
}
