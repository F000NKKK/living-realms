package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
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

    record Entry(UUID settlement, UUID founder, Identifier dimension, BlockPos position) {}

    private static final Codec<Entry> ENTRY = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("settlement").forGetter(Entry::settlement),
            UUIDUtil.CODEC.fieldOf("founder").forGetter(Entry::founder),
            Identifier.CODEC.fieldOf("dimension").forGetter(Entry::dimension),
            BlockPos.CODEC.fieldOf("position").forGetter(Entry::position)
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
            if (stocks.entries.putIfAbsent(entry.settlement(), entry) != null) {
                return DataResult.error(() -> "Duplicate construction stock settlement");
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
        var pos = entry.position();
        var point = new BlockPoint(pos.getX(), pos.getY(), pos.getZ());
        return settlement.territory().contains(point) ? some(point) : none();
    }

    enum Change { ASSIGNED, SAME, REFUSED }

    Change assign(Settlement settlement, BlockPoint source) {
        if (!settlement.territory().contains(source)) return Change.REFUSED;
        var dimension = Identifier.parse(settlement.dimension().toString());
        var assignment = new Entry(settlement.id(), settlement.founder(), dimension,
                new BlockPos(source.x(), source.y(), source.z()));
        var previous = entries.get(settlement.id());
        if (assignment.equals(previous)) return Change.SAME;
        if (previous == null && entries.size() >= CAPACITY) return Change.REFUSED;
        entries.put(settlement.id(), assignment);
        return Change.ASSIGNED;
    }

    void queueSave(MinecraftServer server) {
        server.getDataStorage().set(TYPE, this);
    }
}
