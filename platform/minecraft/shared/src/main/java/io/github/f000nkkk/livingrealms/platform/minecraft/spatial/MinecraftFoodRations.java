package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.Settlement;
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

/** One confirmed stock visit per resident and simulation day. Owner-thread confined. */
final class MinecraftFoodRations extends SavedData {
    private static final int CAPACITY = 256;
    static final int MAX_DAILY_RESIDENTS = 8192;
    private static final int FULL = CitizenResourcePolicy.FOOD_UNITS_PER_CITIZEN;
    private static final Identifier ID = Identifier.fromNamespaceAndPath("livingrealms", "food_rations");

    record Meal(UUID citizen, int units) {}
    record Nutrition(UUID citizen, int debt) {}
    record Receipt(UUID settlement, UUID founder, Identifier dimension, BlockPos stock,
            long day, List<Meal> meals, List<Nutrition> nutrition) {
        Receipt {
            meals = List.copyOf(meals);
            nutrition = List.copyOf(nutrition);
        }
        boolean valid() {
            if (day < -1 || meals.size() > MAX_DAILY_RESIDENTS || nutrition.size() > MAX_DAILY_RESIDENTS
                    || (day == -1 && (!meals.isEmpty() || !nutrition.isEmpty()))) return false;
            UUID previous = null;
            for (var meal : meals) {
                if (meal.units() < 0 || meal.units() > FULL
                        || (previous != null && previous.compareTo(meal.citizen()) >= 0)) return false;
                previous = meal.citizen();
            }
            previous = null;
            for (var row : nutrition) {
                if (row.debt() == 0 || !CitizenNutritionPolicy.validDebt(row.debt())
                        || (previous != null && previous.compareTo(row.citizen()) >= 0)) return false;
                previous = row.citizen();
            }
            return true;
        }
        long demand() { return (long) meals.size() * FULL; }
        int consumed() { return meals.stream().mapToInt(Meal::units).sum(); }
        int units(UUID citizen, long currentDay) {
            if (day != currentDay) return -1;
            int low = 0, high = meals.size() - 1;
            while (low <= high) {
                int middle = (low + high) >>> 1;
                var entry = meals.get(middle);
                int order = entry.citizen().compareTo(citizen);
                if (order == 0) return entry.units();
                if (order < 0) low = middle + 1;
                else high = middle - 1;
            }
            return -1;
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
        int knownDebt(UUID citizen, long currentDay) {
            int value = debt(citizen);
            return value > 0 || units(citizen, currentDay) >= 0 ? value : -1;
        }
        int workUnits(UUID citizen, long currentDay) {
            return CitizenNutritionPolicy.workUnits(debt(citizen), units(citizen, currentDay));
        }
        BlockPoint point() { return new BlockPoint(stock.getX(), stock.getY(), stock.getZ()); }
        boolean matches(Settlement value, BlockPoint source) {
            return settlement.equals(value.id()) && founder.equals(value.founder())
                    && dimension.toString().equals(value.dimension().toString()) && point().equals(source);
        }
    }

    private static final Codec<Meal> MEAL = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("citizen").forGetter(Meal::citizen),
            Codec.INT.fieldOf("units").forGetter(Meal::units)
    ).apply(instance, Meal::new));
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
            MEAL.listOf(0, MAX_DAILY_RESIDENTS).fieldOf("meals").forGetter(Receipt::meals),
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
                return DataResult.error(() -> "Invalid or duplicate meal receipt");
        }
        if (registry.entries.values().stream().mapToLong(entry -> entry.meals().size()).sum() > MAX_DAILY_RESIDENTS
                || registry.entries.values().stream().mapToLong(entry -> entry.nutrition().size()).sum() > MAX_DAILY_RESIDENTS)
            return DataResult.error(() -> "Meal ledger capacity exceeded");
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
        if (previous != null && (!previous.founder().equals(settlement.founder())
                || !previous.dimension().toString().equals(settlement.dimension().toString()))) return false;
        entries.put(settlement.id(), new Receipt(settlement.id(), settlement.founder(),
                Identifier.parse(settlement.dimension().toString()), new BlockPos(stock.x(), stock.y(), stock.z()),
                previous == null ? -1 : previous.day(), previous == null ? List.of() : previous.meals(),
                previous == null ? List.of() : previous.nutrition()));
        setDirty();
        return true;
    }

    /** Retire completed observation windows without inventing meals or changing debt.
     * Advance the day watermark too: expired observations must never be replayable.
     */
    boolean advanceDay(long day) {
        if (day < 0) throw new IllegalArgumentException("Invalid meal day");
        boolean changed = false;
        for (var entry : entries.entrySet()) {
            var previous = entry.getValue();
            if (previous.day() >= day) continue;
            entry.setValue(new Receipt(previous.settlement(), previous.founder(), previous.dimension(),
                    previous.stock(), day, List.of(), previous.nutrition()));
            changed = true;
        }
        if (changed) setDirty();
        return changed;
    }

    /** Caller must independently authorize resident membership and exact native stock. */
    boolean due(Receipt receipt, long day, UUID citizen) {
        return receipt != null && day >= 0 && day >= receipt.day()
                && receipt == get(receipt.settlement()) && receipt.units(citizen, day) < 0;
    }

    private boolean fits(Receipt next) {
        long meals = next.meals().size();
        long nutrition = next.nutrition().size();
        for (var entry : entries.values()) {
            if (entry.settlement().equals(next.settlement())) continue;
            meals += entry.meals().size();
            nutrition += entry.nutrition().size();
        }
        return meals <= MAX_DAILY_RESIDENTS && nutrition <= MAX_DAILY_RESIDENTS;
    }

    final class Prepared {
        private final Receipt previous;
        private final Receipt next;
        private boolean attempted;
        private Prepared(Receipt previous, Receipt next) {
            this.previous = previous;
            this.next = next;
        }
        void publish() {
            if (attempted) throw new IllegalStateException("Meal preparation already consumed");
            attempted = true;
            if (get(previous.settlement()) != previous || !fits(next))
                throw new IllegalStateException("Stale meal preparation");
            entries.put(next.settlement(), next);
            setDirty();
        }
    }

    /** Prepare before native inventory mutation. Zero units is a real observed shortage. */
    Prepared prepareMeal(Receipt receipt, long day, UUID citizen, int units) {
        if (!due(receipt, day, citizen) || units < 0 || units > FULL)
            throw new IllegalArgumentException("Invalid meal transition");
        var meals = new ArrayList<Meal>(day == receipt.day() ? receipt.meals() : List.of());
        meals.add(new Meal(citizen, units));
        meals.sort(Comparator.comparing(Meal::citizen));
        var nutrition = new ArrayList<>(receipt.nutrition());
        int debt = CitizenNutritionPolicy.nextDebt(receipt.debt(citizen), units);
        nutrition.removeIf(row -> row.citizen().equals(citizen));
        if (debt > 0) nutrition.add(new Nutrition(citizen, debt));
        nutrition.sort(Comparator.comparing(Nutrition::citizen));
        var next = new Receipt(receipt.settlement(), receipt.founder(), receipt.dimension(), receipt.stock(),
                day, meals, nutrition);
        if (!fits(next)) throw new IllegalArgumentException("Meal ledger capacity exceeded");
        return new Prepared(receipt, next);
    }

    void queueSave(MinecraftServer server) { server.getDataStorage().set(TYPE, this); }
}
