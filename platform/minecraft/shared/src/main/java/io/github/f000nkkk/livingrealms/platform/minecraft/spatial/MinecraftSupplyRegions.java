package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.Settlement;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.spatial.DemographicSupplySurvey;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Owner-created infrastructure designations, never cached resources or inventory authority. */
final class MinecraftSupplyRegions extends SavedData {
    static final int CAPACITY = 8;
    private static final Identifier ID = Identifier.fromNamespaceAndPath("livingrealms", "supply_regions");

    record Bakery(BlockPos stock, BlockPos bench, int target) {
        BlockPoint source() { return point(stock); }
        BlockPoint workplace() { return point(bench); }
        boolean usesStock(BlockPoint current) { return source().equals(current); }
        boolean valid() { return (target == 16 || target == 32 || target == 64)
                && !stock.equals(bench) && MinecraftStarterWorkshop.sameChunk(source(), workplace()); }
    }

    private static final Codec<Bakery> BAKERY = RecordCodecBuilder.create(instance -> instance.group(
            BlockPos.CODEC.fieldOf("stock").forGetter(Bakery::stock),
            BlockPos.CODEC.fieldOf("bench").forGetter(Bakery::bench),
            Codec.INT.fieldOf("target").forGetter(Bakery::target)
    ).apply(instance, Bakery::new));

    record Region(UUID settlement, UUID founder, Identifier dimension, BlockPos min, BlockPos max,
            BlockPos marker, boolean capital, Optional<Bakery> bakery) {
        Cuboid bounds() { return new Cuboid(point(min), point(max)); }
        BlockPoint anchor() { return point(marker); }
        boolean valid() {
            return min.getX() <= max.getX() && min.getY() <= max.getY() && min.getZ() <= max.getZ()
                    && bounds().fitsVolume(DemographicSupplySurvey.MAX_CELLS)
                    && bakery.map(policy -> policy.valid() && bounds().contains(policy.source())).orElse(true);
        }
        boolean matches(Settlement current, BlockPoint anchor) {
            return settlement.equals(current.id()) && founder.equals(current.founder())
                    && dimension.toString().equals(current.dimension().toString()) && anchor().equals(anchor)
                    && current.territory().contains(anchor)
                    && DemographicSupplySurvey.eligible(bounds(), current.territory());
        }
    }

    private static final Codec<Region> REGION = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("settlement").forGetter(Region::settlement),
            UUIDUtil.CODEC.fieldOf("founder").forGetter(Region::founder),
            Identifier.CODEC.fieldOf("dimension").forGetter(Region::dimension),
            BlockPos.CODEC.fieldOf("min").forGetter(Region::min),
            BlockPos.CODEC.fieldOf("max").forGetter(Region::max),
            BlockPos.CODEC.fieldOf("marker").forGetter(Region::marker),
            Codec.BOOL.fieldOf("capital").forGetter(Region::capital),
            BAKERY.optionalFieldOf("bakery").forGetter(Region::bakery)
    ).apply(instance, Region::new));

    static final Codec<MinecraftSupplyRegions> CODEC = REGION.listOf(0, CAPACITY)
            .fieldOf("regions").codec().comapFlatMap(MinecraftSupplyRegions::decode,
                    registry -> new ArrayList<>(registry.regions.values()));
    private static final SavedDataType<MinecraftSupplyRegions> TYPE =
            new SavedDataType<>(ID, MinecraftSupplyRegions::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    private final Map<UUID, Region> regions = new LinkedHashMap<>();

    private static DataResult<MinecraftSupplyRegions> decode(List<Region> saved) {
        var registry = new MinecraftSupplyRegions();
        for (var region : saved) {
            if (!region.valid() || registry.overlaps(region)
                    || registry.regions.putIfAbsent(region.settlement(), region) != null) {
                return DataResult.error(() -> "Invalid, overlapping or duplicate supply designation");
            }
        }
        return DataResult.success(registry);
    }

    static Option<MinecraftSupplyRegions> open(MinecraftServer server) {
        var stored = server.getDataStorage().get(TYPE);
        if (stored != null) return some(stored);
        var path = ID.withSuffix(".dat").resolveAgainst(server.getWorldPath(LevelResource.DATA));
        return Files.notExists(path, LinkOption.NOFOLLOW_LINKS) ? some(new MinecraftSupplyRegions()) : none();
    }

    Region get(UUID settlement) { return regions.get(settlement); }
    List<Region> entries() { return List.copyOf(regions.values()); }

    private boolean overlaps(Region candidate) {
        return regions.values().stream().anyMatch(other -> !other.settlement().equals(candidate.settlement())
                && other.dimension().equals(candidate.dimension()) && other.bounds().intersects(candidate.bounds()));
    }

    boolean assign(Settlement settlement, BlockPoint anchor, boolean capital, Cuboid bounds) {
        var candidate = new Region(settlement.id(), settlement.founder(),
                Identifier.parse(settlement.dimension().toString()), block(bounds.min()), block(bounds.max()),
                block(anchor), capital, Optional.empty());
        if (!candidate.valid() || !candidate.matches(settlement, anchor) || overlaps(candidate)
                || (!regions.containsKey(settlement.id()) && regions.size() >= CAPACITY)) return false;
        regions.put(settlement.id(), candidate);
        return true;
    }

    boolean configureBakery(Settlement settlement, BlockPoint anchor, Optional<Bakery> policy) {
        var current = get(settlement.id());
        if (current == null || !current.matches(settlement, anchor)
                || policy.filter(value -> !value.valid() || !current.bounds().contains(value.source())
                        || !settlement.territory().contains(value.workplace())).isPresent()) return false;
        regions.put(settlement.id(), new Region(current.settlement(), current.founder(), current.dimension(),
                current.min(), current.max(), current.marker(), current.capital(), policy));
        return true;
    }

    boolean clear(UUID settlement) { return regions.remove(settlement) != null; }

    void queueSave(MinecraftServer server) { server.getDataStorage().set(TYPE, this); }

    private static BlockPos block(BlockPoint point) { return new BlockPos(point.x(), point.y(), point.z()); }
    private static BlockPoint point(BlockPos position) { return new BlockPoint(position.getX(), position.getY(), position.getZ()); }
}
