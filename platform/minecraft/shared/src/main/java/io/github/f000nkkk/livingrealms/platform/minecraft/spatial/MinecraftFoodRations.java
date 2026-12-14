package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.core.NonNullList;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import io.github.f000nkkk.livingrealms.platform.minecraft.mixin.BarrelInventoryInvoker;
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

    private record Archive(List<Receipt> rations, List<MinecraftMealCargo> cargo, List<UUID> uncertainReturns,
            List<UUID> uncertainPickups) {}
    private static final Codec<Archive> ARCHIVE = RecordCodecBuilder.create(instance -> instance.group(
            ENTRY.listOf(0, CAPACITY).fieldOf("rations").forGetter(Archive::rations),
            MinecraftMealCargo.CODEC.listOf(0, MinecraftMealCargo.CAPACITY)
                    .fieldOf("meal_cargo").forGetter(Archive::cargo),
            UUIDUtil.CODEC.listOf(0, MinecraftMealCargo.CAPACITY)
                    .fieldOf("uncertain_returns").forGetter(Archive::uncertainReturns),
            UUIDUtil.CODEC.listOf(0, MinecraftMealCargo.CAPACITY)
                    .fieldOf("uncertain_pickups").forGetter(Archive::uncertainPickups)
    ).apply(instance, Archive::new));
    static final Codec<MinecraftFoodRations> CODEC = ARCHIVE.comapFlatMap(MinecraftFoodRations::decode,
            registry -> new Archive(new ArrayList<>(registry.entries.values()), new ArrayList<>(registry.cargo.values()),
                    registry.uncertainReturns.stream().sorted().toList(), registry.uncertainPickups.stream().sorted().toList()));
    private static final SavedDataType<MinecraftFoodRations> TYPE =
            new SavedDataType<>(ID, MinecraftFoodRations::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    private final Map<UUID, Receipt> entries = new LinkedHashMap<>();
    private final Map<UUID, MinecraftMealCargo> cargo = new LinkedHashMap<>();
    // Temporary reentrancy guard; known uncertain outcomes persist across normal saves.
    private final Set<UUID> returning = new HashSet<>();
    private final Set<UUID> pickingUp = new HashSet<>();
    private final Set<UUID> uncertainReturns = new HashSet<>();
    private final Set<UUID> uncertainPickups = new HashSet<>();
    // Owner-thread, bounded by the quarantine set. New incidents receive new review identities.
    private final Map<UUID, Review> reviewIncidents = new LinkedHashMap<>();

    private static DataResult<MinecraftFoodRations> decode(Archive saved) {
        var registry = new MinecraftFoodRations();
        for (var entry : saved.rations()) {
            if (!entry.valid() || registry.entries.putIfAbsent(entry.settlement(), entry) != null)
                return DataResult.error(() -> "Invalid or duplicate meal receipt");
        }
        if (registry.entries.values().stream().mapToLong(entry -> entry.meals().size()).sum() > MAX_DAILY_RESIDENTS
                || registry.entries.values().stream().mapToLong(entry -> entry.nutrition().size()).sum() > MAX_DAILY_RESIDENTS)
            return DataResult.error(() -> "Meal ledger capacity exceeded");
        for (var held : saved.cargo()) {
            var receipt = registry.get(held.settlement());
            if (!held.valid() || receipt == null || registry.cargo.containsKey(held.carrier())
                    || registry.hasCargoFor(held.beneficiary())
                    || (receipt.day() >= held.pickupDay() && receipt.units(held.beneficiary(), receipt.day()) >= 0))
                return DataResult.error(() -> "Invalid or duplicate portable meal cargo");
            registry.cargo.put(held.carrier(), held);
        }
        for (var carrier : saved.uncertainReturns()) {
            if (!registry.cargo.containsKey(carrier) || !registry.uncertainReturns.add(carrier))
                return DataResult.error(() -> "Invalid or duplicate uncertain meal return");
        }
        for (var carrier : saved.uncertainPickups()) {
            if (!registry.cargo.containsKey(carrier) || registry.uncertainReturns.contains(carrier)
                    || !registry.uncertainPickups.add(carrier))
                return DataResult.error(() -> "Invalid or duplicate uncertain meal pickup");
        }
        return DataResult.success(registry);
    }

    static Option<MinecraftFoodRations> open(MinecraftServer server) {
        var stored = server.getDataStorage().get(TYPE);
        if (stored != null) return some(stored);
        var path = ID.withSuffix(".dat").resolveAgainst(server.getWorldPath(LevelResource.DATA));
        return Files.notExists(path, LinkOption.NOFOLLOW_LINKS) ? some(new MinecraftFoodRations()) : none();
    }

    Receipt get(UUID settlement) { return entries.get(settlement); }

    /** Food production uses the consumption stock once explicitly assigned.
     * An unavailable or stale assignment must not silently redirect food to construction.
     * Before the first assignment only, allow the existing construction stock bootstrap.
     */
    BlockPoint productionStock(Settlement settlement, Receipt authorized, BlockPoint construction) {
        var assigned = get(settlement.id());
        if (assigned == null)
            return construction != null && settlement.territory().contains(construction) ? construction : null;
        return assigned == authorized && assigned.matches(settlement, assigned.point())
                && settlement.territory().contains(assigned.point()) ? assigned.point() : null;
    }

    boolean enable(Settlement settlement, BlockPoint stock) {
        if (stock == null || !settlement.territory().contains(stock)) return false;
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
        return observationDue(receipt, day, citizen) && !hasCargoFor(citizen);
    }

    private boolean observationDue(Receipt receipt, long day, UUID citizen) {
        return receipt != null && day >= 0 && day >= receipt.day()
                && receipt == get(receipt.settlement()) && receipt.units(citizen, day) < 0;
    }

    MinecraftMealCargo cargo(UUID carrier) { return cargo.get(carrier); }

    /** A renderer may show only confirmed custody in the resident's own settlement. */
    MinecraftMealCargo visibleCargo(UUID carrier, UUID settlement) {
        var held = cargo.get(carrier);
        return held != null && held.settlement().equals(settlement) && !returnBlocked(carrier) ? held : null;
    }

    /** Detached bounded recovery candidates; physical authorization is not implied. */
    List<MinecraftMealCargo> cargoSnapshot() { return List.copyOf(cargo.values()); }

    boolean returnBlocked(UUID carrier) {
        return returning.contains(carrier) || uncertainReturns.contains(carrier) || uncertainPickups.contains(carrier);
    }

    enum Uncertainty { PICKUP, RETURN }
    enum Reconciliation { IN_CUSTODY, NOT_IN_CUSTODY }

    /** Immutable observation of one exact quarantined record. No stock or ration mutation. */
    record Review(MinecraftMealCargo held, Uncertainty uncertainty) {}

    Review review(UUID carrier) {
        var held = cargo.get(carrier);
        if (held == null || returning.contains(carrier) || pickingUp.contains(carrier)) return null;
        if (uncertainPickups.contains(carrier))
            return reviewIncidents.computeIfAbsent(carrier, ignored -> new Review(held, Uncertainty.PICKUP));
        if (uncertainReturns.contains(carrier))
            return reviewIncidents.computeIfAbsent(carrier, ignored -> new Review(held, Uncertainty.RETURN));
        return null;
    }

    /** Operator assertion after external inventory reconciliation. Never insert food into a
     * barrel or credit nutrition. Caller authenticates the world owner and consumes a review ticket.
     */
    boolean reconcile(Review expected, Reconciliation decision) {
        if (expected == null || decision == null) return false;
        var held = expected.held();
        var current = review(held.carrier());
        if (current != expected) return false;
        if (decision == Reconciliation.NOT_IN_CUSTODY) cargo.remove(held.carrier());
        uncertainPickups.remove(held.carrier());
        uncertainReturns.remove(held.carrier());
        reviewIncidents.remove(held.carrier());
        setDirty();
        return true;
    }

    private boolean hasCargoFor(UUID beneficiary) {
        return cargo.values().stream().anyMatch(held -> held.beneficiary().equals(beneficiary));
    }

    boolean pickupAllowed(Receipt receipt, long day, UUID carrier, UUID beneficiary) {
        return due(receipt, day, beneficiary) && !cargo.containsKey(carrier)
                && cargo.size() < MinecraftMealCargo.CAPACITY && !carrier.equals(beneficiary);
    }

    final class PreparedPickup {
        private final Receipt receipt;
        private final MinecraftMealCargo held;
        private final MinecraftDailyFood.Plan plan;
        private boolean attempted;
        private PreparedPickup(Receipt receipt, MinecraftMealCargo held, MinecraftDailyFood.Plan plan) {
            this.receipt = receipt;
            this.held = held;
            this.plan = plan;
        }

        /** Reserve uncertain custody before attempting native publication. On known refusal
         * discard the intent; on exception keep it quarantined, never spend it automatically.
         */
        boolean transfer(Container stock, Consumer<NonNullList<ItemStack>> publish) {
            if (attempted) return false;
            attempted = true;
            if (!pickupAllowed(receipt, held.pickupDay(), held.carrier(), held.beneficiary())) return false;
            cargo.put(held.carrier(), held);
            uncertainPickups.add(held.carrier());
            setDirty();
            pickingUp.add(held.carrier());
            try {
                if (!plan.commit(stock, publish)) {
                    cargo.remove(held.carrier());
                    uncertainPickups.remove(held.carrier());
                    setDirty();
                    return false;
                }
                if (!plan.claimCargo()) throw new IllegalStateException("Unconfirmed portable meal pickup");
                uncertainPickups.remove(held.carrier());
                setDirty();
                return true;
            } finally {
                pickingUp.remove(held.carrier());
            }
        }

        /** Invoke only after the exact native stock debit succeeded. */
        void publish() {
            if (attempted) throw new IllegalStateException("Meal pickup already consumed");
            attempted = true;
            if (!pickupAllowed(receipt, held.pickupDay(), held.carrier(), held.beneficiary()) || !plan.claimCargo())
                throw new IllegalStateException("Stale or unconfirmed meal pickup");
            cargo.put(held.carrier(), held);
            setDirty();
        }
    }

    /** No ration is recorded at pickup. Only the exact positive debited food enters custody. */
    PreparedPickup preparePickup(Receipt receipt, long day, UUID carrier, UUID beneficiary,
            MinecraftDailyFood.Plan plan) {
        if (!pickupAllowed(receipt, day, carrier, beneficiary))
            throw new IllegalArgumentException("Invalid meal pickup");
        var held = new MinecraftMealCargo(receipt.settlement(), carrier, beneficiary, day, receipt.stock(), plan.portions());
        if (!held.valid() || held.units() != plan.consumed()) throw new IllegalArgumentException("Invalid meal cargo");
        if (!plan.reserveCargo()) throw new IllegalArgumentException("Meal plan already reserved or attempted");
        return new PreparedPickup(receipt, held, plan);
    }

    /** Runtime pickup: exact barrel, single stock publication, persisted uncertain intent. */
    boolean pickupFromStock(Receipt receipt, long day, UUID carrier, UUID beneficiary,
            BarrelBlockEntity stock, MinecraftDailyFood.Plan plan) {
        if (receipt == null || stock == null || !receipt.stock().equals(stock.getBlockPos())
                || !(stock instanceof BarrelInventoryInvoker invoker)) return false;
        return preparePickup(receipt, day, carrier, beneficiary, plan).transfer(stock, replacement -> {
            invoker.livingRealms$replaceItems(replacement);
            stock.setChanged();
        });
    }

    /** Return only to the current authorized stock, including an explicitly reassigned barrel.
     * Caller must establish live owner/settlement authorization and physical carrier arrival.
     */
    boolean returnToStock(Receipt receipt, MinecraftMealCargo held, BarrelBlockEntity stock) {
        if (receipt == null || stock == null || !receipt.stock().equals(stock.getBlockPos())
                || !(stock instanceof BarrelInventoryInvoker invoker)) return false;
        return returnCargo(receipt, held, stock, replacement -> {
            invoker.livingRealms$replaceItems(replacement);
            stock.setChanged();
        });
    }

    /** Owner-thread transaction. Test seam for the exact native inventory publication.
     * A throwing callback has an uncertain outcome; retain cargo and persist quarantine.
     */
    boolean returnCargo(Receipt receipt, MinecraftMealCargo held, Container stock,
            Consumer<NonNullList<ItemStack>> publish) {
        return returnCargo(receipt, held, stock, publish, food -> new ItemStack(food.item()));
    }

    boolean returnCargo(Receipt receipt, MinecraftMealCargo held, Container stock,
            Consumer<NonNullList<ItemStack>> publish,
            java.util.function.Function<MinecraftMealCargo.Food, ItemStack> stacks) {
        if (held == null || receipt == null || cargo.get(held.carrier()) != held
                || !receipt.settlement().equals(held.settlement()) || get(held.settlement()) != receipt
                || returnBlocked(held.carrier())) return false;
        var plan = MinecraftMealReturn.prepare(stock, held, stacks);
        if (plan == null) return false;
        returning.add(held.carrier());
        try {
            if (!plan.commit(stock, publish)) return false;
            cargo.remove(held.carrier());
            setDirty();
            return true;
        } catch (RuntimeException failure) {
            // Native publication may have occurred. Do not retry even after a normal reload.
            uncertainReturns.add(held.carrier());
            setDirty();
            throw failure;
        } finally {
            returning.remove(held.carrier());
        }
    }

    /** Caller verifies live caregiver, recipient, membership and actual delivery reach. */
    Prepared prepareDelivery(Receipt receipt, long day, MinecraftMealCargo held) {
        if (held == null || cargo.get(held.carrier()) != held || returnBlocked(held.carrier()) || !held.valid()
                || receipt == null || !receipt.settlement().equals(held.settlement())
                || day < held.pickupDay() || !observationDue(receipt, day, held.beneficiary()))
            throw new IllegalArgumentException("Invalid meal delivery");
        return prepareObservation(receipt, day, held.beneficiary(), held.units(), held);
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
        private final UUID beneficiary;
        private final MinecraftMealCargo delivery;
        private boolean attempted;
        private Prepared(Receipt previous, Receipt next, UUID beneficiary, MinecraftMealCargo delivery) {
            this.previous = previous;
            this.next = next;
            this.beneficiary = beneficiary;
            this.delivery = delivery;
        }
        void publish() {
            if (attempted) throw new IllegalStateException("Meal preparation already consumed");
            attempted = true;
            if (!observationDue(previous, next.day(), beneficiary) || !fits(next)
                    || (delivery == null ? hasCargoFor(beneficiary) : cargo.get(delivery.carrier()) != delivery
                            || returnBlocked(delivery.carrier())))
                throw new IllegalStateException("Stale meal preparation");
            entries.put(next.settlement(), next);
            if (delivery != null) cargo.remove(delivery.carrier());
            setDirty();
        }
    }

    /** Prepare before native inventory mutation. Zero units is a real observed shortage. */
    Prepared prepareMeal(Receipt receipt, long day, UUID citizen, int units) {
        if (!due(receipt, day, citizen) || units < 0 || units > FULL)
            throw new IllegalArgumentException("Invalid meal transition");
        return prepareObservation(receipt, day, citizen, units, null);
    }

    private Prepared prepareObservation(Receipt receipt, long day, UUID citizen, int units,
            MinecraftMealCargo delivery) {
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
        return new Prepared(receipt, next, citizen, delivery);
    }

    void queueSave(MinecraftServer server) { server.getDataStorage().set(TYPE, this); }
}
