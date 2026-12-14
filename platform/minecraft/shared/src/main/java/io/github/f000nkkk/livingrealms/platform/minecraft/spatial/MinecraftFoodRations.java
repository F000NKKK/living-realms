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
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.Settlement;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenRationAllocation;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenResourcePolicy;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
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

/** Daily receipts persist on normal world saves, independent of supply-area reassignment. */
final class MinecraftFoodRations extends SavedData {
    private static final int CAPACITY = 256;
    static final int MAX_DAILY_RESIDENTS = 8192;
    private static final Identifier ID = Identifier.fromNamespaceAndPath("livingrealms", "food_rations");
    record Receipt(UUID settlement, UUID founder, Identifier dimension, BlockPos stock,
            long day, long demand, int consumed, List<UUID> roster) {
        Receipt { roster = List.copyOf(roster); }
        boolean valid() { return day >= -1 && demand >= 0 && consumed >= 0 && consumed <= demand
                && (day != -1 || (demand == 0 && consumed == 0))
                && roster.size() <= MAX_DAILY_RESIDENTS && CitizenRationAllocation.validRoster(roster)
                && (roster.isEmpty() || (day >= 0 && demand == (long) roster.size() * CitizenResourcePolicy.FOOD_UNITS_PER_CITIZEN)); }
        int units(UUID citizen, long currentDay) {
            return day == currentDay ? CitizenRationAllocation.units(roster, day, consumed, citizen) : -1;
        }
        Receipt withoutRoster() {
            return roster.isEmpty() ? this : new Receipt(settlement, founder, dimension, stock, day, demand, consumed, List.of());
        }
        BlockPoint point() { return new BlockPoint(stock.getX(), stock.getY(), stock.getZ()); }
        boolean matches(Settlement value, BlockPoint source) {
            return settlement.equals(value.id()) && founder.equals(value.founder())
                    && dimension.toString().equals(value.dimension().toString()) && point().equals(source);
        }
    }

    private static final Codec<Receipt> ENTRY = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("settlement").forGetter(Receipt::settlement),
            UUIDUtil.CODEC.fieldOf("founder").forGetter(Receipt::founder),
            Identifier.CODEC.fieldOf("dimension").forGetter(Receipt::dimension),
            BlockPos.CODEC.fieldOf("stock").forGetter(Receipt::stock),
            Codec.LONG.fieldOf("day").forGetter(Receipt::day),
            Codec.LONG.fieldOf("demand").forGetter(Receipt::demand),
            Codec.INT.fieldOf("consumed").forGetter(Receipt::consumed),
            UUIDUtil.CODEC.listOf(0, MAX_DAILY_RESIDENTS).optionalFieldOf("roster", List.of()).forGetter(Receipt::roster)
    ).apply(instance, Receipt::new));

    static final Codec<MinecraftFoodRations> CODEC = ENTRY.listOf(0, CAPACITY)
            .fieldOf("rations").codec().comapFlatMap(MinecraftFoodRations::decode,
                    registry -> new ArrayList<>(registry.entries.values()));
    private static final SavedDataType<MinecraftFoodRations> TYPE =
            new SavedDataType<>(ID, MinecraftFoodRations::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    private final Map<UUID, Receipt> entries = new LinkedHashMap<>();

    private static DataResult<MinecraftFoodRations> decode(List<Receipt> saved) {
        var registry = new MinecraftFoodRations();
        for (var entry : saved) {
            if (!entry.valid() || registry.entries.putIfAbsent(entry.settlement(), entry) != null)
                return DataResult.error(() -> "Invalid or duplicate ration receipt");
        }
        if (registry.entries.values().stream().mapToLong(entry -> entry.roster().size()).sum() > MAX_DAILY_RESIDENTS)
            return DataResult.error(() -> "Ration roster capacity exceeded");
        return DataResult.success(registry);
    }

    static Option<MinecraftFoodRations> open(MinecraftServer server) {
        var stored = server.getDataStorage().get(TYPE);
        if (stored != null) return some(stored);
        var path = ID.withSuffix(".dat").resolveAgainst(server.getWorldPath(LevelResource.DATA));
        return Files.notExists(path, LinkOption.NOFOLLOW_LINKS) ? some(new MinecraftFoodRations()) : none();
    }

    Receipt get(UUID settlement) { return entries.get(settlement); }
    boolean enable(Settlement settlement, BlockPoint stock) {
        var previous = get(settlement.id());
        if (previous == null && entries.size() >= CAPACITY) return false;
        entries.put(settlement.id(), new Receipt(settlement.id(), settlement.founder(),
                Identifier.parse(settlement.dimension().toString()), new BlockPos(stock.x(), stock.y(), stock.z()),
                previous == null ? -1 : previous.day(), previous == null ? 0 : previous.demand(),
                previous == null ? 0 : previous.consumed(), previous == null ? List.of() : previous.roster()));
        return true;
    }

    boolean due(Receipt receipt, long day) {
        return receipt != null && day >= 0 && receipt.equals(get(receipt.settlement())) && day > receipt.day();
    }

    void record(Receipt receipt, long day, long demand, int consumed) {
        record(receipt, day, demand, consumed, List.of());
    }

    boolean canAllocate(Receipt receipt, long day, List<UUID> roster) {
        if (!due(receipt, day) || roster.size() > MAX_DAILY_RESIDENTS || !CitizenRationAllocation.validRoster(roster)) return false;
        long retained = entries.values().stream().filter(entry -> entry.day() >= day
                && !entry.settlement().equals(receipt.settlement())).mapToLong(entry -> entry.roster().size()).sum();
        return retained + roster.size() <= MAX_DAILY_RESIDENTS;
    }

    void record(Receipt receipt, long day, long demand, int consumed, List<UUID> roster) {
        var next = new Receipt(receipt.settlement(), receipt.founder(), receipt.dimension(), receipt.stock(),
                day, demand, consumed, roster);
        if (!canAllocate(receipt, day, roster) || !next.valid()) throw new IllegalArgumentException("Invalid ration transition");
        entries.replaceAll((id, old) -> old.day() < day ? old.withoutRoster() : old);
        entries.put(receipt.settlement(), next);
    }

    void queueSave(MinecraftServer server) { server.getDataStorage().set(TYPE, this); }
}
