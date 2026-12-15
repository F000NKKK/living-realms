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
import io.github.f000nkkk.livingrealms.core.knowledge.StarterWoodSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.Settlement;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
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

/** Small, owner-thread world metadata; a location designation is not extraction authority. */
final class MinecraftConstructionStocks extends SavedData {

    private static final int CAPACITY = 256; // Shared settlement registry bound.
    private static final Identifier ID = Identifier.fromNamespaceAndPath("livingrealms", "construction_stocks");

    record Quarry(BlockPos min, BlockPos max) {
        Cuboid bounds() { return new Cuboid(point(min), point(max)); }

        boolean valid(BlockPoint stock) {
            return min.getX() <= max.getX() && min.getY() <= max.getY() && min.getZ() <= max.getZ()
                    && StarterSupplyQuarry.validSource(bounds(), stock);
        }
    }

    private static final Codec<Quarry> QUARRY = RecordCodecBuilder.create(instance -> instance.group(
            BlockPos.CODEC.fieldOf("min").forGetter(Quarry::min),
            BlockPos.CODEC.fieldOf("max").forGetter(Quarry::max)
    ).apply(instance, Quarry::new));

    record Grove(BlockPos min, BlockPos max, List<BlockPos> clearedRoots) {
        Cuboid bounds() { return new Cuboid(point(min), point(max)); }

        boolean valid(BlockPoint stock) {
            if (min.getX() > max.getX() || min.getY() > max.getY() || min.getZ() > max.getZ()
                    || !validGrove(bounds(), stock) || clearedRoots.size() > StarterWoodSearch.MAX_ROOTS) return false;
            var roots = StarterWoodSearch.roots(bounds());
            return clearedRoots.stream().distinct().count() == clearedRoots.size()
                    && clearedRoots.stream().allMatch(root -> roots.contains(point(root)));
        }
    }

    private static final Codec<Grove> GROVE = RecordCodecBuilder.create(instance -> instance.group(
            BlockPos.CODEC.fieldOf("min").forGetter(Grove::min),
            BlockPos.CODEC.fieldOf("max").forGetter(Grove::max),
            BlockPos.CODEC.listOf(0, StarterWoodSearch.MAX_ROOTS).optionalFieldOf("cleared_roots", List.of())
                    .forGetter(Grove::clearedRoots)
    ).apply(instance, Grove::new));

    record Entry(UUID settlement, UUID founder, Identifier dimension, BlockPos position,
            Optional<Quarry> quarry, Optional<BlockPos> workshop, Optional<Grove> grove) {}

    private static final Codec<Entry> ENTRY = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("settlement").forGetter(Entry::settlement),
            UUIDUtil.CODEC.fieldOf("founder").forGetter(Entry::founder),
            Identifier.CODEC.fieldOf("dimension").forGetter(Entry::dimension),
            BlockPos.CODEC.fieldOf("position").forGetter(Entry::position),
            QUARRY.optionalFieldOf("quarry").forGetter(Entry::quarry),
            BlockPos.CODEC.optionalFieldOf("workshop").forGetter(Entry::workshop),
            GROVE.optionalFieldOf("grove").forGetter(Entry::grove)
    ).apply(instance, Entry::new));

    static final Codec<MinecraftConstructionStocks> CODEC = ENTRY.listOf(0, CAPACITY)
            .fieldOf("sources").codec().comapFlatMap(MinecraftConstructionStocks::decode,
                    stock -> new ArrayList<>(stock.entries.values()));
    private static final SavedDataType<MinecraftConstructionStocks> TYPE =
            new SavedDataType<>(ID, MinecraftConstructionStocks::new, CODEC,
                    DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final Map<UUID, Entry> entries = new LinkedHashMap<>();

    private static DataResult<MinecraftConstructionStocks> decode(List<Entry> saved) {
        var stocks = new MinecraftConstructionStocks();
        for (var entry : saved) {
            if (entry.quarry().filter(quarry -> !quarry.valid(point(entry.position()))).isPresent()
                    || entry.workshop().filter(bench -> !validWorkshop(point(entry.position()), point(bench))
                            || entry.quarry().filter(quarry -> StarterSupplyQuarry.touchesColumn(
                                    quarry.bounds(), point(bench))).isPresent()).isPresent()
                    || entry.grove().filter(grove -> !grove.valid(point(entry.position()))
                            || entry.quarry().filter(quarry -> overlapsColumns(grove.bounds(), quarry.bounds())).isPresent()
                            || entry.workshop().filter(bench -> StarterSupplyQuarry.touchesColumn(
                                    grove.bounds(), point(bench))).isPresent()).isPresent()
                    || stocks.entries.putIfAbsent(entry.settlement(), entry) != null) {
                return DataResult.error(() -> "Invalid extraction designation or duplicate construction stock settlement");
            }
        }
        return DataResult.success(stocks);
    }

    /** Load on server startup; do not silently replace an unreadable existing file. */
    static Option<MinecraftConstructionStocks> open(MinecraftServer server) {
        var shared = server.getDataStorage().get(TYPE);
        if (shared != null) return some(shared);
        var path = ID.withSuffix(".dat").resolveAgainst(server.getWorldPath(LevelResource.DATA));
        return Files.notExists(path, LinkOption.NOFOLLOW_LINKS) ? some(new MinecraftConstructionStocks()) : none();
    }

    Option<BlockPoint> source(Settlement settlement) {
        Entry entry = entries.get(settlement.id());
        if (entry == null || !entry.founder().equals(settlement.founder())
                || !entry.dimension().toString().equals(settlement.dimension().toString())) return none();
        var point = point(entry.position());
        return settlement.territory().contains(point) ? some(point) : none();
    }

    /** Explicit designation, not a live extraction permit. Recheck the current plan at admission. */
    Option<Cuboid> quarry(Settlement settlement) {
        if (source(settlement).isNone()) return none();
        var entry = entries.get(settlement.id());
        var area = entry.quarry().filter(value -> value.valid(point(entry.position())))
                .map(Quarry::bounds).filter(value -> settlement.territory().contains(value.min())
                        && settlement.territory().contains(value.max())).orElse(null);
        return area == null ? none() : some(area);
    }

    Change assignQuarry(Settlement settlement, Cuboid area) {
        var stock = source(settlement);
        if (!stock.isSomeAnd(point -> StarterSupplyQuarry.validSource(area, point))
                || !settlement.territory().contains(area.min()) || !settlement.territory().contains(area.max())) {
            return Change.REFUSED;
        }
        var previous = entries.get(settlement.id());
        if (previous.workshop().filter(bench -> StarterSupplyQuarry.touchesColumn(area, point(bench))).isPresent()
                || previous.grove().filter(grove -> overlapsColumns(area, grove.bounds())).isPresent()) {
            return Change.REFUSED;
        }
        var quarry = new Quarry(block(area.min()), block(area.max()));
        if (previous.quarry().filter(quarry::equals).isPresent()) return Change.SAME;
        entries.put(settlement.id(), new Entry(previous.settlement(), previous.founder(),
                previous.dimension(), previous.position(), Optional.of(quarry), previous.workshop(), previous.grove()));
        return Change.ASSIGNED;
    }

    private static boolean validWorkshop(BlockPoint stock, BlockPoint bench) {
        return !stock.equals(bench) && MinecraftStarterWorkshop.sameChunk(stock, bench);
    }

    /** Previously authorized, successfully used workbench, not a native availability proof. */
    Option<BlockPoint> workshop(Settlement settlement) {
        if (source(settlement).isNone()) return none();
        var entry = entries.get(settlement.id());
        var bench = entry.workshop().map(MinecraftConstructionStocks::point)
                .filter(settlement.territory()::contains).orElse(null);
        return bench == null ? none() : some(bench);
    }

    Change assignWorkshop(Settlement settlement, BlockPoint bench) {
        if (!source(settlement).isSomeAnd(stock -> validWorkshop(stock, bench))
                || !settlement.territory().contains(bench)) return Change.REFUSED;
        var previous = entries.get(settlement.id());
        if (previous.quarry().filter(quarry -> StarterSupplyQuarry.touchesColumn(quarry.bounds(), bench)).isPresent()
                || previous.grove().filter(grove -> StarterSupplyQuarry.touchesColumn(grove.bounds(), bench)).isPresent()) {
            return Change.REFUSED;
        }
        var selected = block(bench);
        if (previous.workshop().filter(selected::equals).isPresent()) return Change.SAME;
        entries.put(settlement.id(), new Entry(previous.settlement(), previous.founder(),
                previous.dimension(), previous.position(), previous.quarry(), Optional.of(selected), previous.grove()));
        return Change.ASSIGNED;
    }

    static boolean overlapsColumns(Cuboid first, Cuboid second) {
        return first.min().x() <= second.max().x() && second.min().x() <= first.max().x()
                && first.min().z() <= second.max().z() && second.min().z() <= first.max().z();
    }

    private static boolean validGrove(Cuboid area, BlockPoint stock) {
        return !StarterWoodSearch.roots(area).isEmpty() && !StarterSupplyQuarry.touchesColumn(area, stock);
    }

    /** Previously authorized successful harvest; live terrain and demand must still be checked. */
    Option<Cuboid> grove(Settlement settlement) {
        if (source(settlement).isNone()) return none();
        var area = entries.get(settlement.id()).grove().map(Grove::bounds)
                .filter(value -> settlement.territory().contains(value.min())
                        && settlement.territory().contains(value.max())).orElse(null);
        return area == null ? none() : some(area);
    }

    Change assignGrove(Settlement settlement, Cuboid area) {
        if (!source(settlement).isSomeAnd(stock -> validGrove(area, stock))
                || !settlement.territory().contains(area.min()) || !settlement.territory().contains(area.max())) {
            return Change.REFUSED;
        }
        var previous = entries.get(settlement.id());
        if (previous.quarry().filter(quarry -> overlapsColumns(area, quarry.bounds())).isPresent()
                || previous.workshop().filter(bench -> StarterSupplyQuarry.touchesColumn(area, point(bench))).isPresent()) {
            return Change.REFUSED;
        }
        if (previous.grove().filter(grove -> grove.bounds().equals(area)).isPresent()) return Change.SAME;
        var selected = new Grove(block(area.min()), block(area.max()), List.of());
        entries.put(settlement.id(), new Entry(previous.settlement(), previous.founder(),
                previous.dimension(), previous.position(), previous.quarry(), previous.workshop(), Optional.of(selected)));
        return Change.ASSIGNED;
    }

    /** Exact confirmed felling positions, never inferred from ordinary empty terrain. */
    List<BlockPoint> clearedRoots(Settlement settlement) {
        if (grove(settlement).isNone()) return List.of();
        return entries.get(settlement.id()).grove().orElseThrow().clearedRoots().stream()
                .map(MinecraftConstructionStocks::point).toList();
    }

    /** Caller supplies the exact current depot and grove and a confirmed native outcome. */
    Change recordClearedRoot(Settlement settlement, BlockPoint stock, Cuboid area, BlockPoint root) {
        return updateClearedRoot(settlement, stock, area, root, true);
    }

    Change recordPlantedRoot(Settlement settlement, BlockPoint stock, Cuboid area, BlockPoint root) {
        return updateClearedRoot(settlement, stock, area, root, false);
    }

    private Change updateClearedRoot(Settlement settlement, BlockPoint stock, Cuboid area, BlockPoint root,
            boolean cleared) {
        if (!source(settlement).isSomeAnd(stock::equals) || !grove(settlement).isSomeAnd(area::equals)
                || !StarterWoodSearch.roots(area).contains(root)) return Change.REFUSED;
        var previous = entries.get(settlement.id());
        var grove = previous.grove().orElseThrow();
        var position = block(root);
        if (grove.clearedRoots().contains(position) == cleared) return Change.SAME;
        var roots = new ArrayList<>(grove.clearedRoots());
        if (cleared) roots.add(position);
        else roots.remove(position);
        var updated = new Grove(grove.min(), grove.max(), List.copyOf(roots));
        entries.put(settlement.id(), new Entry(previous.settlement(), previous.founder(),
                previous.dimension(), previous.position(), previous.quarry(), previous.workshop(), Optional.of(updated)));
        return Change.ASSIGNED;
    }

    private static BlockPos block(BlockPoint point) { return new BlockPos(point.x(), point.y(), point.z()); }
    private static BlockPoint point(BlockPos pos) { return new BlockPoint(pos.getX(), pos.getY(), pos.getZ()); }

    enum Change { ASSIGNED, SAME, REFUSED }

    Change assign(Settlement settlement, BlockPoint source) {
        if (!settlement.territory().contains(source)) return Change.REFUSED;
        if (source(settlement).isSomeAnd(source::equals)) return Change.SAME;
        var dimension = Identifier.parse(settlement.dimension().toString());
        // A changed depot or owner invalidates the old quarry designation.
        var assignment = new Entry(settlement.id(), settlement.founder(), dimension, block(source), Optional.empty(), Optional.empty(), Optional.empty());
        var previous = entries.get(settlement.id());
        if (previous == null && entries.size() >= CAPACITY) return Change.REFUSED;
        entries.put(settlement.id(), assignment);
        return Change.ASSIGNED;
    }

    void queueSave(MinecraftServer server) {
        server.getDataStorage().set(TYPE, this);
    }
}
