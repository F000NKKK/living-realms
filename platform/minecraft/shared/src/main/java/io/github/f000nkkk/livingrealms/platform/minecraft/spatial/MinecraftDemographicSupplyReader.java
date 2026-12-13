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

    /** Read actual tilled soil and wheat; never load chunks or change blocks. */
    static StarterFarm.Survey farm(
            ServerPlayer owner, Cuboid field, Cuboid territory) {
        if (!StarterFarm.eligible(field, territory)) {
            return new StarterFarm.Survey(
                    StarterFarm.Status.INVALID, 0, 0, 0);
        }
        var bounds = new Cuboid(new BlockPoint(field.min().x(), field.min().y() - 1, field.min().z()), field.max());
        var reader = new MinecraftDemographicSupplyReader(owner, bounds);
        return StarterFarm.survey(field, territory, reader::farmCell);
    }

    static java.util.List<StarterFarm.Work> farmOffers(ServerPlayer owner, Cuboid field, Cuboid territory) {
        if (!StarterFarm.eligible(field, territory)) return java.util.List.of();
        var bounds = new Cuboid(new BlockPoint(field.min().x(), field.min().y() - 1, field.min().z()), field.max());
        var reader = new MinecraftDemographicSupplyReader(owner, bounds);
        return StarterFarm.harvestOffers(field, territory, reader::farmCell);
    }

    static java.util.List<StarterFarm.Work> plantingOffers(ServerPlayer owner, Cuboid field, Cuboid territory) {
        if (!StarterFarm.eligible(field, territory)) return java.util.List.of();
        var bounds = new Cuboid(new BlockPoint(field.min().x(), field.min().y() - 1, field.min().z()), field.max());
        var reader = new MinecraftDemographicSupplyReader(owner, bounds);
        return StarterFarm.plantingOffers(field, territory, reader::farmCell);
    }

    /** Caller owns a single-use work order, and must verify the live resident at its stance. */
    static boolean harvestCrop(ServerPlayer owner, Cuboid field, Cuboid territory, StarterFarm.Work work) {
        if (!field.contains(work.crop()) || field.contains(work.stance())
                || !territory.contains(work.stance()) || work.crop().y() != work.stance().y()
                || Math.abs((long) work.crop().x() - work.stance().x())
                    + Math.abs((long) work.crop().z() - work.stance().z()) != 1
                || !MinecraftStarterWoodSurvey.dropsEnabled(owner)
                || !StarterFarm.eligible(field, territory)) return false;
        var bounds = new Cuboid(new BlockPoint(field.min().x(), field.min().y() - 1, field.min().z()), field.max());
        var reader = new MinecraftDemographicSupplyReader(owner, bounds);
        var survey = StarterFarm.survey(field, territory, reader::farmCell);
        if (!survey.founded() || reader.farmCell(work.crop()) != StarterFarm.Cell.MATURE) return false;
        var crop = work.crop();
        return owner.level().destroyBlock(new BlockPos(crop.x(), crop.y(), crop.z()), true);
    }

    private StarterFarm.Cell farmCell(BlockPoint point) {
        var crop = new BlockPos(point.x(), point.y(), point.z());
        var soil = crop.below();
        var cropChunk = loadedAuthorized(crop);
        var soilChunk = loadedAuthorized(soil);
        if (cropChunk == null || soilChunk == null) return StarterFarm.Cell.UNKNOWN;
        if (!soilChunk.getBlockState(soil).is(Blocks.FARMLAND)) return StarterFarm.Cell.INVALID;
        var state = cropChunk.getBlockState(crop);
        if (state.isAir()) return StarterFarm.Cell.EMPTY;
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
