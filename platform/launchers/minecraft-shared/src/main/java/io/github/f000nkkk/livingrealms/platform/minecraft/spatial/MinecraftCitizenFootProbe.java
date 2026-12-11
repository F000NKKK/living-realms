package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.HashMap;
import java.util.Map;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenAscentRehearsal;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBodyShape.StandingBoots;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Fresh, bounded vanilla collision-shape observation for the read-only foot rehearsal. */
final class MinecraftCitizenFootProbe {

    private static final int CHUNK_BLOCKS = 16;
    private static final int MAX_STATE_READS = 24;
    private static final int MAX_SHAPE_COORDINATES = 17;
    static final double SOLE_RADIUS = 1.0 / 16;
    private static final double CONTACT_DEPTH = 1.0 / 1024;

    private MinecraftCitizenFootProbe() {}

    static Option<CitizenFootSupport> sample(ServerLevel level, BlockPoint cell) {
        return observe(level, cell).support();
    }

    record Observation(boolean available, Option<CitizenFootSupport> support) {}

    static Observation observe(ServerLevel level, BlockPoint cell) {
        if (!level.getServer().isSameThread() || (long) cell.y() - 1 < level.getMinY()
                || (long) cell.y() >= (long) level.getMinY() + level.getHeight()) return new Observation(false, none());
        var feet = new BlockPos(cell.x(), cell.y(), cell.z());
        var view = new LoadedShapeView(level, feet);
        var fluid = view.getFluidState(feet);
        if (!view.available) return new Observation(false, none());
        if (!fluid.isEmpty()) return new Observation(true, none());
        CitizenFootSupport best = null;
        for (var supportingBlock : new BlockPos[]{feet.below(), feet}) {
            var state = view.getBlockState(supportingBlock);
            if (!view.available) return new Observation(false, none());
            if (!state.getFluidState().isEmpty()) return new Observation(true, none());
            var shape = state.getCollisionShape(view, supportingBlock);
            if (!view.available || !boundedShape(shape)) return new Observation(false, none());
            double top = shape.max(Axis.Y, 0.5, 0.5);
            double offset = ((long) supportingBlock.getY() - cell.y()) + top;
            if (!(offset >= 0 && offset < 1) || (best != null && offset <= best.offset())) continue;
            // Accept coplanar rectangles as a union, but not a gap between them.
            var sole = Shapes.box(0.5 - SOLE_RADIUS, top - CONTACT_DEPTH, 0.5 - SOLE_RADIUS,
                    0.5 + SOLE_RADIUS, top, 0.5 + SOLE_RADIUS);
            if (!Shapes.joinIsNotEmpty(sole, shape, BooleanOp.ONLY_FIRST)) {
                var point = new BlockPoint(supportingBlock.getX(), supportingBlock.getY(), supportingBlock.getZ());
                best = new CitizenFootSupport(cell, point, offset);
            }
        }
        return new Observation(true, best == null ? none() : some(best));
    }

    /** Diagnostic only: this off-centre position cannot be stored in a Rest. */
    static Option<CitizenFootSupport.Feet> approachLanding(ServerLevel level, BlockPoint target,
            int dx, int dz, StandingBoots boots, java.util.function.Predicate<CitizenFootSupport.Feet> clearance) {
        if (!level.getServer().isSameThread()) return none();
        var pos = new BlockPos(target.x(), target.y(), target.z());
        var view = new LoadedShapeView(level, pos);
        var state = view.getBlockState(pos);
        if (!view.available || !state.getFluidState().isEmpty()) return none();
        var shape = state.getCollisionShape(view, pos);
        return view.available ? approachLanding(shape, target, dx, dz, boots, clearance) : none();
    }

    static Option<CitizenFootSupport.Feet> approachLanding(VoxelShape shape, BlockPoint target,
            int dx, int dz, StandingBoots boots, java.util.function.Predicate<CitizenFootSupport.Feet> clearance) {
        if (Math.abs((long) dx) + Math.abs((long) dz) != 1 || !boundedShape(shape)) return none();
        // Search only toward the edge adjoining the current cell. Rational
        // samples never round across a voxel boundary.
        for (int step = 1; step <= 7; step++) {
            double x = .5 - dx * (step / 16.0);
            double z = .5 - dz * (step / 16.0);
            // VoxelShape orders orthogonal axes cyclically: for Y, Z then X.
            double y = shape.max(Axis.Y, z, x);
            if (!(y > 0 && y <= .5)) continue;
            var feet = new CitizenFootSupport.Feet(target.x() + x, target.y() + y, target.z() + z);
            if (coversStandingBoots(shape, target, feet, dx, dz, boots) && clearance.test(feet)) return some(feet);
        }
        return none();
    }

    private static boolean coversStandingBoots(VoxelShape shape, BlockPoint target, CitizenFootSupport.Feet feet,
            int dx, int dz, StandingBoots boots) {
        double x = feet.x() - target.x();
        double z = feet.z() - target.z();
        double y = feet.y() - target.y();
        double halfX = dx == 0 ? boots.halfWidth() : boots.halfDepth();
        double halfZ = dz == 0 ? boots.halfWidth() : boots.halfDepth();
        for (int side : new int[]{-1, 1}) {
            double footX = x + side * dz * boots.lateral();
            double footZ = z + side * dx * boots.lateral();
            var contact = Shapes.box(footX - halfX, y - CONTACT_DEPTH, footZ - halfZ,
                    footX + halfX, y, footZ + halfZ);
            if (Shapes.joinIsNotEmpty(contact, shape, BooleanOp.ONLY_FIRST)) return false;
        }
        return true;
    }

    static boolean supportsSoles(ServerLevel level, CitizenFootSupport support,
            CitizenFootSupport.Feet first, CitizenFootSupport.Feet second) {
        return supportsContacts(level, support, first, second, SOLE_RADIUS);
    }

    static boolean supportsGrasp(ServerLevel level, CitizenFootSupport target, CitizenAscentRehearsal.Grasp grasp) {
        return supportsContacts(level, target, grasp.left(), grasp.right(), grasp.halfWidth());
    }

    private static boolean supportsContacts(ServerLevel level, CitizenFootSupport support,
            CitizenFootSupport.Feet first, CitizenFootSupport.Feet second, double halfWidth) {
        if (!level.getServer().isSameThread()) return false;
        var block = support.support();
        var pos = new BlockPos(block.x(), block.y(), block.z());
        var view = new LoadedShapeView(level, pos);
        var state = view.getBlockState(pos);
        if (!state.getFluidState().isEmpty()) return false;
        var shape = state.getCollisionShape(view, pos);
        return view.available && boundedShape(shape) && coversContact(shape, block, first, halfWidth)
                && coversContact(shape, block, second, halfWidth);
    }

    static boolean coversContact(VoxelShape shape, BlockPoint support, CitizenFootSupport.Feet center,
            double halfWidth) {
        double x = center.x() - support.x(), y = center.y() - support.y(), z = center.z() - support.z();
        var contact = Shapes.box(x - halfWidth, y - CONTACT_DEPTH, z - halfWidth,
                x + halfWidth, y, z + halfWidth);
        return !Shapes.joinIsNotEmpty(contact, shape, BooleanOp.ONLY_FIRST);
    }

    private static boolean boundedShape(VoxelShape shape) {
        for (var axis : Axis.values()) {
            if (shape.getCoords(axis).size() > MAX_SHAPE_COORDINATES) return false;
        }
        return true;
    }

    /** Request-local cache only. A replacement/toggle is always observed by the next query. */
    private static final class LoadedShapeView implements BlockGetter {
        private final ServerLevel level;
        private final BlockPos origin;
        private final Map<BlockPos, BlockState> states = new HashMap<>();
        private boolean available = true;

        private LoadedShapeView(ServerLevel level, BlockPos origin) {
            this.level = level;
            this.origin = origin;
        }

        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinY() { return level.getMinY(); }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            available = false;
            return null;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            var seen = states.get(pos);
            if (seen != null) return seen;
            if (states.size() >= MAX_STATE_READS || Math.abs((long) pos.getX() - origin.getX()) > 1
                    || Math.abs((long) pos.getZ() - origin.getZ()) > 1
                    || Math.abs((long) pos.getY() - origin.getY()) > 2
                    || pos.getY() < getMinY() || (long) pos.getY() >= (long) getMinY() + getHeight()) {
                return unavailable();
            }
            var chunk = level.getChunkSource().getChunkNow(Math.floorDiv(pos.getX(), CHUNK_BLOCKS),
                    Math.floorDiv(pos.getZ(), CHUNK_BLOCKS));
            if (chunk == null) return unavailable();
            var state = chunk.getBlockState(pos);
            if (!Identifier.DEFAULT_NAMESPACE.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace())) {
                return unavailable();
            }
            states.put(pos.immutable(), state);
            return state;
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        private BlockState unavailable() {
            available = false;
            return Blocks.AIR.defaultBlockState();
        }
    }
}
