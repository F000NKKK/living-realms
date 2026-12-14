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
import io.github.f000nkkk.livingrealms.core.settlement.CitizenNutritionPolicy;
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
    /** Positive, bounded deficit from confirmed ration days only. */
    record Nutrition(UUID citizen, int debt) {}
    record Receipt(UUID settlement, UUID founder, Identifier dimension, BlockPos stock,
            long day, long demand, int consumed, List<UUID> roster, List<Nutrition> nutrition) {
        Receipt {
            roster = List.copyOf(roster);
            nutrition = List.copyOf(nutrition);
        }
        private boolean validNutrition() {
            if (nutrition.size() > MAX_DAILY_RESIDENTS || (day < 0 && !nutrition.isEmpty())) return false;
            UUID previous = null;
            for (var entry : nutrition) {
                if (entry.debt() == 0 || !CitizenNutritionPolicy.validDebt(entry.debt())
                        || (previous != null && previous.compareTo(entry.citizen()) >= 0)) return false;
                previous = entry.citizen();
            }
            return true;
        }
        int debt(UUID citizen) {
            int low = 0, high = nutrition.size() - 1;
            while (low <= high) {
                int middle = (low + high) >>> 1;
                var entry = nutrition.get(middle);
                int order = entry.citizen().compareTo(citizen);
                if (order == 0) return entry.debt();
                if (order < 0) low = middle + 1;
                else high = middle - 1;
            }
            return 0;
        }
        boolean valid() { return day >= -1 && demand >= 0 && consumed >= 0 && consumed <= demand
                && (day != -1 || (demand == 0 && consumed == 0))
                && roster.size() <= MAX_DAILY_RESIDENTS && CitizenRationAllocation.validRoster(roster) && validNutrition()
                && (roster.isEmpty() || (day >= 0 && demand == (long) roster.size() * CitizenResourcePolicy.FOOD_UNITS_PER_CITIZEN)); }
        int units(UUID citizen, long currentDay) {
            return day == currentDay ? CitizenRationAllocation.units(roster, day, consumed, citizen) : -1;
        }
        /** Positive persisted debt is evidence even on an unobserved day.
         * A missing sparse entry establishes zero only for a confirmed current member. */
        int knownDebt(UUID citizen, long currentDay) {
            int value = debt(citizen);
            return value > 0 || units(citizen, currentDay) >= 0 ? value : -1;
        }
        /** Preserve the daily fatigue floor, and allow accumulated debt to prolong recovery. */
        int workUnits(UUID citizen, long currentDay) {
            return CitizenNutritionPolicy.workUnits(debt(citizen), units(citizen, currentDay));
        }
        Receipt withoutRoster() {
            return roster.isEmpty() ? this : new Receipt(settlement, founder, dimension, stock, day, demand, consumed, List.of(), nutrition);
        }
        BlockPoint point() { return new BlockPoint(stock.getX(), stock.getY(), stock.getZ()); }
        boolean matches(Settlement value, BlockPoint source) {
            return settlement.equals(value.id()) && founder.equals(value.founder())
                    && dimension.toString().equals(value.dimension().toString()) && point().equals(source);
        }
    }

    private static final Codec<Nutrition> NUTRITION = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("citizen").forGetter(Nutrition::citizen),
            Codec.INT.fieldOf("debt").forGetter(Nutrition::debt)
    ).apply(instance, Nutrition::new));

    private static final Codec<Receipt> ENTRY = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("settlement").forGetter(Receipt::settlement),
            UUIDUtil.CODEC.fieldOf("founder").forGetter(Receipt::founder),
            Identifier.CODEC.fieldOf("dimension").forGetter(Receipt::dimension),
            BlockPos.CODEC.fieldOf("stock").forGetter(Receipt::stock),
            Codec.LONG.fieldOf("day").forGetter(Receipt::day),
            Codec.LONG.fieldOf("demand").forGetter(Receipt::demand),
            Codec.INT.fieldOf("consumed").forGetter(Receipt::consumed),
            UUIDUtil.CODEC.listOf(0, MAX_DAILY_RESIDENTS).fieldOf("roster").forGetter(Receipt::roster),
            NUTRITION.listOf(0, MAX_DAILY_RESIDENTS).fieldOf("nutrition").forGetter(Receipt::nutrition)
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
        if (registry.entries.values().stream().mapToLong(entry -> entry.nutrition().size()).sum() > MAX_DAILY_RESIDENTS)
            return DataResult.error(() -> "Nutrition ledger capacity exceeded");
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
                previous == null ? 0 : previous.consumed(), previous == null ? List.of() : previous.roster(),
                previous == null ? List.of() : previous.nutrition()));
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
        long retainedNutrition = entries.values().stream()
                .filter(entry -> !entry.settlement().equals(receipt.settlement()))
                .mapToLong(entry -> entry.nutrition().size()).sum();
        return retained + roster.size() <= MAX_DAILY_RESIDENTS
                && retainedNutrition + Math.max(roster.size(), roster.isEmpty() ? receipt.nutrition().size() : 0)
                <= MAX_DAILY_RESIDENTS;
    }

    /** Prepared on the owner thread before a native debit; publication is single-use. */
    final class Prepared {
        private final Receipt previous;
        private final Receipt next;
        private boolean attempted;

        private Prepared(Receipt previous, Receipt next) {
            this.previous = previous;
            this.next = next;
        }

        void publish() {
            if (attempted) throw new IllegalStateException("Ration preparation already consumed");
            attempted = true;
            if (!canAllocate(previous, next.day(), next.roster()))
                throw new IllegalStateException("Stale ration preparation");
            entries.replaceAll((id, old) -> old.day() < next.day() ? old.withoutRoster() : old);
            entries.put(next.settlement(), next);
        }
    }

    void record(Receipt receipt, long day, long demand, int consumed, List<UUID> roster) {
        prepare(receipt, day, demand, consumed, roster).publish();
    }

    Prepared prepare(Receipt receipt, long day, long demand, int consumed, List<UUID> roster) {
        var candidate = new Receipt(receipt.settlement(), receipt.founder(), receipt.dimension(), receipt.stock(),
                day, demand, consumed, roster, List.of());
        if (!canAllocate(receipt, day, roster) || !candidate.valid()) throw new IllegalArgumentException("Invalid ration transition");
        // Legacy aggregate-only receipts cannot establish individual nutrition.
        // Confirmed empty settlements clear departed residents, but unknown membership does not.
        var nutrition = new ArrayList<Nutrition>();
        if (roster.isEmpty() && demand > 0) {
            nutrition.addAll(receipt.nutrition());
        } else {
            for (var citizen : roster) {
                int units = candidate.units(citizen, day);
                int debt = CitizenNutritionPolicy.nextDebt(receipt.debt(citizen), units);
                if (debt > 0) nutrition.add(new Nutrition(citizen, debt));
            }
        }
        var next = new Receipt(candidate.settlement(), candidate.founder(), candidate.dimension(), candidate.stock(),
                day, demand, consumed, roster, nutrition);
        return new Prepared(receipt, next);
    }

    void queueSave(MinecraftServer server) { server.getDataStorage().set(TYPE, this); }
}
