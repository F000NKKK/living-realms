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
import io.github.f000nkkk.livingrealms.core.settlement.CitizenMentorship;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.Settlement;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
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

/** Small owner-thread designation registry, independent of temporary lesson leases. */
final class MinecraftStudyAreas extends SavedData {
    static final int CAPACITY = 32;
    private static final Identifier ID = Identifier.fromNamespaceAndPath("livingrealms", "study_areas");

    record Entry(UUID settlement, UUID founder, Identifier dimension, BlockPos anchor,
            BlockPos min, BlockPos max) {
        Cuboid bounds() {
            return new Cuboid(point(min), point(max));
        }

        boolean matches(Settlement current, BlockPoint marker) {
            return settlement.equals(current.id()) && founder.equals(current.founder())
                    && dimension.toString().equals(current.dimension().toString()) && point(anchor).equals(marker)
                    && current.territory().contains(marker)
                    && CitizenMentorship.studyAreaEligible(bounds(), current.territory());
        }
    }

    private static final Codec<Entry> ENTRY = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("settlement").forGetter(Entry::settlement),
            UUIDUtil.CODEC.fieldOf("founder").forGetter(Entry::founder),
            Identifier.CODEC.fieldOf("dimension").forGetter(Entry::dimension),
            BlockPos.CODEC.fieldOf("anchor").forGetter(Entry::anchor),
            BlockPos.CODEC.fieldOf("min").forGetter(Entry::min),
            BlockPos.CODEC.fieldOf("max").forGetter(Entry::max)
    ).apply(instance, Entry::new));

    static final Codec<MinecraftStudyAreas> CODEC = ENTRY.listOf(0, CAPACITY)
            .fieldOf("areas").codec().comapFlatMap(MinecraftStudyAreas::decode,
                    registry -> new ArrayList<>(registry.entries.values()));
    private static final SavedDataType<MinecraftStudyAreas> TYPE =
            new SavedDataType<>(ID, MinecraftStudyAreas::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final Map<UUID, Entry> entries = new LinkedHashMap<>();

    private static DataResult<MinecraftStudyAreas> decode(List<Entry> saved) {
        var registry = new MinecraftStudyAreas();
        for (var entry : saved) {
            try {
                if (!entry.bounds().fitsVolume(CitizenMentorship.MAX_STUDY_CELLS)) {
                    return DataResult.error(() -> "Study area exceeds cell limit");
                }
            } catch (IllegalArgumentException invalid) {
                return DataResult.error(() -> "Invalid study area corners");
            }
            if (registry.entries.putIfAbsent(entry.settlement(), entry) != null) {
                return DataResult.error(() -> "Duplicate study area settlement");
            }
        }
        return DataResult.success(registry);
    }

    /** Follow native world-data lifecycle, without overwriting an unreadable file. */
    static Option<MinecraftStudyAreas> open(MinecraftServer server) {
        var stored = server.getDataStorage().get(TYPE);
        if (stored != null) return some(stored);
        var path = ID.withSuffix(".dat").resolveAgainst(server.getWorldPath(LevelResource.DATA));
        return Files.notExists(path, LinkOption.NOFOLLOW_LINKS) ? some(new MinecraftStudyAreas()) : none();
    }

    Option<Entry> entry(UUID settlement) {
        var stored = entries.get(settlement);
        return stored == null ? none() : some(stored);
    }

    enum Change { ASSIGNED, SAME, REFUSED }

    Change assign(Settlement settlement, BlockPoint anchor, Cuboid area) {
        if (!settlement.territory().contains(anchor)
                || !CitizenMentorship.studyAreaEligible(area, settlement.territory())) return Change.REFUSED;
        var assignment = new Entry(settlement.id(), settlement.founder(),
                Identifier.parse(settlement.dimension().toString()), block(anchor), block(area.min()), block(area.max()));
        var previous = entries.get(settlement.id());
        if (assignment.equals(previous)) return Change.SAME;
        if (previous == null && entries.size() >= CAPACITY) return Change.REFUSED;
        entries.put(settlement.id(), assignment);
        return Change.ASSIGNED;
    }

    /** The caller authenticates the current owner. A stale owned designation can be removed. */
    boolean clear(Settlement settlement) {
        var previous = entries.get(settlement.id());
        if (previous == null || !previous.founder().equals(settlement.founder())) return false;
        return entries.remove(settlement.id(), previous);
    }

    void queueSave(MinecraftServer server) {
        server.getDataStorage().set(TYPE, this);
    }

    private static BlockPos block(BlockPoint point) {
        return new BlockPos(point.x(), point.y(), point.z());
    }

    private static BlockPoint point(BlockPos position) {
        return new BlockPoint(position.getX(), position.getY(), position.getZ());
    }
}
