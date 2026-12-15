package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.settlement.StarterFarm;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.platform.spatial.DemographicSupplySurvey;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.chunk.LevelChunk;

import static java.util.Objects.requireNonNull;

/** No forced loads, loot generation, inventory writes or access outside the opted-in region. */
final class MinecraftDemographicSupplyReader implements DemographicSupplySurvey.Reader {
    private static final int CHUNK_BLOCKS = 16;
    private static final int MAX_CONTAINER_SLOTS = 27;

    private final ServerPlayer owner;
    private final Cuboid region;

    MinecraftDemographicSupplyReader(ServerPlayer owner, Cuboid region) {
        this.owner = requireNonNull(owner);
        this.region = requireNonNull(region);
    }

    private LevelChunk loadedAuthorized(BlockPos pos) {
        var level = owner.level();
        if (!level.getServer().isSameThread() || owner.isSpectator() || !owner.mayBuild()
                || !region.contains(new BlockPoint(pos.getX(), pos.getY(), pos.getZ()))
                || pos.getY() < level.getMinY() || (long) pos.getY() >= (long) level.getMinY() + level.getHeight()
                || !level.getWorldBorder().isWithinBounds(pos) || !level.mayInteract(owner, pos)) return null;
        return level.getChunkSource().getChunkNow(Math.floorDiv(pos.getX(), CHUNK_BLOCKS),
                Math.floorDiv(pos.getZ(), CHUNK_BLOCKS));
    }

    /** Count only intact, ground-level beds within a completed house whose shell
     * is still present. Unknown or unauthorized terrain never grants capacity. */
    static java.util.OptionalInt homeBeds(ServerPlayer owner, MinecraftHomes.Home home) {
        var bounds = home.bounds();
        var shell = new MinecraftDemographicSupplyReader(owner, bounds);
        var plan = io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlan.create(bounds.min(),
                io.github.f000nkkk.livingrealms.platform.spatial.StarterShelterBlueprint.SIDE,
                io.github.f000nkkk.livingrealms.platform.spatial.StarterShelterBlueprint.SIDE,
                io.github.f000nkkk.livingrealms.platform.spatial.StarterShelterBlueprint.WALL_HEIGHT,
                bounds).ok().toOptional().orElseThrow();
        for (int i = 0; i < plan.cellCount(); i++) {
            var role = plan.roleAt(i);
            if (role == io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlan.Role.CLEARANCE) continue;
            var p = plan.positionAt(i);
            var pos = new BlockPos(p.x(), p.y(), p.z());
            var chunk = shell.loadedAuthorized(pos);
            if (chunk == null) return java.util.OptionalInt.empty();
            var state = chunk.getBlockState(pos);
            if (role == io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlan.Role.ENTRANCE) {
                if (!state.isAir()) return java.util.OptionalInt.of(0);
            } else if (!state.is(Blocks.COBBLESTONE)) return java.util.OptionalInt.of(0);
        }
        var layer = home.bedLayer();
        var reader = new MinecraftDemographicSupplyReader(owner, layer);
        int beds = 0;
        for (long z = layer.min().z(); z <= layer.max().z(); z++) {
            for (long x = layer.min().x(); x <= layer.max().x(); x++) {
                var cell = reader.readBed(new BlockPoint((int) x, layer.min().y(), (int) z));
                if (!cell.verified()) return java.util.OptionalInt.empty();
                beds += cell.beds();
            }
        }
        return java.util.OptionalInt.of(beds);
    }

    /** Exact free bed heads and feet in an already authenticated completed house.
     * Both native halves must remain intact, loaded, authorized and unoccupied. */
    static java.util.List<io.github.f000nkkk.livingrealms.core.settlement.CitizenBedReservations.Bed> freeHomeBeds(
            ServerPlayer owner, MinecraftHomes.Home home) {
        if (homeBeds(owner, home).orElse(0) == 0) return java.util.List.of();
        var layer = home.bedLayer();
        var reader = new MinecraftDemographicSupplyReader(owner, layer);
        var beds = new java.util.ArrayList<io.github.f000nkkk.livingrealms.core.settlement.CitizenBedReservations.Bed>();
        for (long z = layer.min().z(); z <= layer.max().z(); z++) {
            for (long x = layer.min().x(); x <= layer.max().x(); x++) {
                var head = new BlockPos((int) x, layer.min().y(), (int) z);
                var chunk = reader.loadedAuthorized(head);
                if (chunk == null) return java.util.List.of();
                var state = chunk.getBlockState(head);
                if (!(state.getBlock() instanceof BedBlock) || state.getValue(BedBlock.PART) != BedPart.HEAD
                        || state.getValue(BedBlock.OCCUPIED)) continue;
                var foot = head.relative(state.getValue(BedBlock.FACING).getOpposite());
                var footChunk = reader.loadedAuthorized(foot);
                if (footChunk == null) continue;
                var other = footChunk.getBlockState(foot);
                if (other.getBlock() != state.getBlock() || other.getValue(BedBlock.PART) != BedPart.FOOT
                        || other.getValue(BedBlock.FACING) != state.getValue(BedBlock.FACING)
                        || other.getValue(BedBlock.OCCUPIED)) continue;
                beds.add(new io.github.f000nkkk.livingrealms.core.settlement.CitizenBedReservations.Bed(
                        MinecraftRealmZones.dimension(owner.level()), new BlockPoint(head.getX(), head.getY(), head.getZ()),
                        new BlockPoint(foot.getX(), foot.getY(), foot.getZ())));
            }
        }
        return java.util.List.copyOf(beds);
    }

    /** Bounded halo for water, attached stems and upper cane segments; never force loads. */
    private static MinecraftDemographicSupplyReader farmReader(ServerPlayer owner, Cuboid field, Cuboid territory) {
        var min = field.min();
        var max = field.max();
        var bounds = new Cuboid(new BlockPoint((int) Math.max(territory.min().x(), (long) min.x() - 1),
                min.y() - 1, (int) Math.max(territory.min().z(), (long) min.z() - 1)),
                new BlockPoint((int) Math.min(territory.max().x(), (long) max.x() + 1),
                        (int) Math.min(territory.max().y(), (long) max.y() + 3),
                        (int) Math.min(territory.max().z(), (long) max.z() + 1)));
        return new MinecraftDemographicSupplyReader(owner, bounds);
    }

    static StarterFarm.Survey farm(ServerPlayer owner, Cuboid field, Cuboid territory) {
        if (!StarterFarm.eligible(field, territory)) return new StarterFarm.Survey(StarterFarm.Status.INVALID, 0, 0, 0);
        var reader = farmReader(owner, field, territory);
        return StarterFarm.survey(field, territory, point -> reader.farmCell(point, field));
    }

    static java.util.List<StarterFarm.Work> farmOffers(ServerPlayer owner, Cuboid field, Cuboid territory) {
        if (!StarterFarm.eligible(field, territory)) return java.util.List.of();
        var reader = farmReader(owner, field, territory);
        return StarterFarm.registeredHarvestOffers(field, territory, point -> reader.farmCell(point, field));
    }

    static java.util.List<StarterFarm.Work> plantingOffers(ServerPlayer owner, Cuboid field, Cuboid territory,
            StarterFarm.Crop crop) {
        if (!StarterFarm.eligible(field, territory)) return java.util.List.of();
        var reader = farmReader(owner, field, territory);
        return StarterFarm.plantingOffers(field, territory, point -> reader.farmCell(point, field), crop);
    }

    static java.util.List<StarterFarm.Work> collectionOffers(ServerPlayer owner, Cuboid field, Cuboid territory) {
        if (!StarterFarm.eligible(field, territory)) return java.util.List.of();
        var reader = farmReader(owner, field, territory);
        return StarterFarm.collectionOffers(field, territory, point -> reader.farmCell(point, field));
    }

    /** Caller owns a single-use work order, and must verify the live resident at its stance. */
    static boolean harvestCrop(ServerPlayer owner, Cuboid field, Cuboid territory, StarterFarm.Work work) {
        if (!MinecraftStarterWoodSurvey.dropsEnabled(owner) || !StarterFarm.eligible(field, territory)) return false;
        var reader = farmReader(owner, field, territory);
        if (!StarterFarm.registeredHarvestOffers(field, territory, point -> reader.farmCell(point, field)).contains(work)) return false;
        var crop = work.crop();
        var pos = new BlockPos(crop.x(), crop.y(), crop.z());
        var state = reader.farmState(pos);
        if (state == null) return false;
        if (state.is(Blocks.SUGAR_CANE)) {
            var top = reader.caneTop(pos);
            if (top == null || top.equals(pos)) return false;
            pos = top;
        }
        // Harvest fruit, mature annual crops or the top cane segment, never its root.
        return owner.level().destroyBlock(pos, true);
    }

    private net.minecraft.world.level.block.state.BlockState farmState(BlockPos pos) {
        var chunk = loadedAuthorized(pos);
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    private static boolean caneSoil(net.minecraft.world.level.block.state.BlockState soil) {
        return soil.is(net.minecraft.tags.BlockTags.DIRT) || soil.is(Blocks.SAND)
                || soil.is(Blocks.RED_SAND) || soil.is(Blocks.MUD);
    }

    private StarterFarm.Cell caneGround(BlockPos soil) {
        boolean unknown = false;
        for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            var state = farmState(soil.relative(side));
            if (state == null) unknown = true;
            else if (state.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) return StarterFarm.Cell.CANE_EMPTY;
        }
        return unknown ? StarterFarm.Cell.UNKNOWN : StarterFarm.Cell.INVALID;
    }

    /** Accept only an observed, bounded natural-height column, preserving its original base. */
    private BlockPos caneTop(BlockPos base) {
        for (int height = 1; height <= 3; height++) {
            if ((long) base.getY() + height > Integer.MAX_VALUE) return null;
            var above = base.above(height);
            var state = farmState(above);
            if (state == null) return null;
            if (!state.is(Blocks.SUGAR_CANE)) return base.above(height - 1);
        }
        return null;
    }

    private boolean stemNear(BlockPos fruit, Cuboid field, boolean pumpkin, boolean attachedOnly) {
        for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            var neighbor = fruit.relative(side);
            if (!field.contains(new BlockPoint(neighbor.getX(), neighbor.getY(), neighbor.getZ()))) continue;
            var state = farmState(neighbor);
            if (state == null) continue;
            var stem = pumpkin ? Blocks.PUMPKIN_STEM : Blocks.MELON_STEM;
            var attached = pumpkin ? Blocks.ATTACHED_PUMPKIN_STEM : Blocks.ATTACHED_MELON_STEM;
            if (!attachedOnly && state.is(stem)) return true;
            if (state.is(attached) && (!attachedOnly || state.getValue(
                    net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING) == side.getOpposite())) return true;
        }
        return false;
    }

    private StarterFarm.Cell farmCell(BlockPoint point, Cuboid field) {
        var pos = new BlockPos(point.x(), point.y(), point.z());
        var soil = farmState(pos.below());
        var state = farmState(pos);
        if (soil == null || state == null) return StarterFarm.Cell.UNKNOWN;
        boolean tilled = soil.is(Blocks.FARMLAND);
        boolean dirt = soil.is(net.minecraft.tags.BlockTags.DIRT);
        if (state.isAir()) {
            if (tilled) return StarterFarm.Cell.EMPTY;
            if (caneSoil(soil)) {
                var ground = caneGround(pos.below());
                if (ground == StarterFarm.Cell.CANE_EMPTY) return ground;
                if (dirt && (stemNear(pos, field, true, false) || stemNear(pos, field, false, false))) {
                    return StarterFarm.Cell.FRUIT_SPACE;
                }
                return ground;
            }
            return StarterFarm.Cell.INVALID;
        }
        if (state.is(Blocks.SUGAR_CANE)) {
            if (!caneSoil(soil)) return StarterFarm.Cell.INVALID;
            var ground = caneGround(pos.below());
            if (ground != StarterFarm.Cell.CANE_EMPTY) return ground;
            var top = caneTop(pos);
            if (top == null) return StarterFarm.Cell.UNKNOWN;
            return top.equals(pos) ? StarterFarm.Cell.GROWING : StarterFarm.Cell.MATURE;
        }
        if (state.is(Blocks.PUMPKIN) || state.is(Blocks.MELON)) {
            return (tilled || dirt) && stemNear(pos, field, state.is(Blocks.PUMPKIN), true)
                    ? StarterFarm.Cell.FRUIT : StarterFarm.Cell.INVALID;
        }
        if (!tilled) return StarterFarm.Cell.INVALID;
        if (state.is(Blocks.PUMPKIN_STEM) || state.is(Blocks.MELON_STEM)
                || state.is(Blocks.ATTACHED_PUMPKIN_STEM) || state.is(Blocks.ATTACHED_MELON_STEM)) {
            return StarterFarm.Cell.GROWING;
        }
        if (!MinecraftFarmCrops.supported(state.getBlock()) || !(state.getBlock() instanceof net.minecraft.world.level.block.CropBlock cropBlock)) {
            return StarterFarm.Cell.INVALID;
        }
        return cropBlock.isMaxAge(state) ? StarterFarm.Cell.MATURE : StarterFarm.Cell.GROWING;
    }

    private DemographicSupplySurvey.Cell readBed(BlockPoint point) {
        return read(point, true);
    }

    @Override
    public DemographicSupplySurvey.Cell read(BlockPoint point) {
        return read(point, false);
    }

    private DemographicSupplySurvey.Cell read(BlockPoint point, boolean bedsOnly) {
        var pos = new BlockPos(point.x(), point.y(), point.z());
        var chunk = loadedAuthorized(pos);
        if (chunk == null) return DemographicSupplySurvey.Cell.UNAVAILABLE;
        var state = chunk.getBlockState(pos);
        if (state.getBlock() instanceof BedBlock) {
            if (state.getValue(BedBlock.PART) != BedPart.HEAD) return DemographicSupplySurvey.Cell.EMPTY;
            var facing = state.getValue(BedBlock.FACING);
            var foot = pos.relative(facing.getOpposite());
            var footChunk = loadedAuthorized(foot);
            if (footChunk == null) return DemographicSupplySurvey.Cell.UNAVAILABLE;
            var other = footChunk.getBlockState(foot);
            if (other.getBlock() != state.getBlock() || other.getValue(BedBlock.PART) != BedPart.FOOT
                    || other.getValue(BedBlock.FACING) != facing) return DemographicSupplySurvey.Cell.UNAVAILABLE;
            return new DemographicSupplySurvey.Cell(true, 0, 1);
        }
        if (bedsOnly || (state.getBlock() != Blocks.CHEST && state.getBlock() != Blocks.BARREL)) {
            return DemographicSupplySurvey.Cell.EMPTY;
        }
        var entity = chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK);
        if (!(entity instanceof RandomizableContainerBlockEntity inventory) || inventory.getLootTable() != null
                || inventory.getContainerSize() > MAX_CONTAINER_SLOTS) return DemographicSupplySurvey.Cell.UNAVAILABLE;
        long food = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            // Poisonous potatoes are a harvest byproduct, not demographic food reserves.
            if (!stack.isEmpty() && stack.has(DataComponents.FOOD)
                    && !stack.is(net.minecraft.world.item.Items.POISONOUS_POTATO)) food += stack.getCount();
        }
        return new DemographicSupplySurvey.Cell(true, food, 0);
    }
}
