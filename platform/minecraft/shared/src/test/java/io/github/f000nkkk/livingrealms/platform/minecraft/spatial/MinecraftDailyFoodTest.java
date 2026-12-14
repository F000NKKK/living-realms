package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.List;
import java.util.UUID;
import com.mojang.serialization.JsonOps;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.Settlement;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftDailyFoodTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack stack(Item item, int count) {
        return new ItemStack(Holder.direct(item, DataComponentMap.builder()
                .set(DataComponents.MAX_STACK_SIZE, 64).build()), count);
    }

    @Test
    void consumesFinishedFoodBeforePlantingMaterialAndLeavesStockUntouchedUntilCommit() {
        var stock = new SimpleContainer(stack(Items.CARROT, 8), stack(Items.BREAD, 3),
                stack(Items.POTATO, 7), stack(Items.WHEAT_SEEDS, 8));
        var plan = MinecraftDailyFood.plan(stock, 2);
        assertEquals(6, plan.demand());
        assertEquals(6, plan.consumed());
        assertEquals(5, plan.replacement().get(0).getCount());
        assertTrue(plan.replacement().get(1).isEmpty());
        assertEquals(7, plan.replacement().get(2).getCount());
        assertEquals(8, plan.replacement().get(3).getCount());
        assertEquals(8, stock.getItem(0).getCount());
        assertEquals(3, stock.getItem(1).getCount());
    }

    @Test
    void shortageCannotConsumeSeedReservesOrPoisonousProduce() {
        var stock = new SimpleContainer(stack(Items.CARROT, 3), stack(Items.CARROT, 3),
                stack(Items.POTATO, 5), stack(Items.POISONOUS_POTATO, 20),
                stack(Items.BEETROOT, 1));
        var plan = MinecraftDailyFood.plan(stock, 4);
        assertEquals(12, plan.demand());
        assertEquals(4, plan.consumed());
        assertEquals(4, plan.replacement().get(0).getCount() + plan.replacement().get(1).getCount());
        assertEquals(4, plan.replacement().get(2).getCount());
        assertEquals(20, plan.replacement().get(3).getCount());
        assertTrue(plan.replacement().get(4).isEmpty());
    }

    @Test
    void zeroPopulationDoesNotConsumeAndDemandDoesNotOverflowInt() {
        var stock = new SimpleContainer(stack(Items.BREAD, 5));
        assertEquals(0, MinecraftDailyFood.plan(stock, 0).consumed());
        assertEquals(5, MinecraftDailyFood.plan(stock, 0).replacement().getFirst().getCount());
        assertEquals(3L * Integer.MAX_VALUE, MinecraftDailyFood.demand(Integer.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> MinecraftDailyFood.demand(-1));
    }

    @Test
    void individualMealUsesOnlyConfirmedStockAndCannotBeReplayed() {
        var stock = new SimpleContainer(stack(Items.BREAD, 2), stack(Items.CARROT, 6));
        var plan = MinecraftDailyFood.planMeal(stock, 3);
        assertEquals(3, plan.demand());
        assertEquals(3, plan.consumed());
        // Diagnostic access to a replacement must not permit editing the real plan.
        plan.replacement().set(1, ItemStack.EMPTY);
        assertTrue(plan.commit(stock, items -> {
            for (int i = 0; i < items.size(); i++) stock.setItem(i, items.get(i));
        }));
        assertTrue(stock.getItem(0).isEmpty());
        assertEquals(5, stock.getItem(1).getCount());
        assertFalse(plan.commit(stock, items -> fail("No repeated debit")));
        assertThrows(IllegalArgumentException.class, () -> MinecraftDailyFood.planMeal(stock, 0));
        assertThrows(IllegalArgumentException.class, () -> MinecraftDailyFood.planMeal(stock, 4));
    }

    @Test
    void changedInventoryOrDifferentContainerRetiresMealPlanWithoutDebit() {
        var stock = new SimpleContainer(stack(Items.BREAD, 5), stack(Items.WHEAT_SEEDS, 8));
        var plan = MinecraftDailyFood.planMeal(stock, 2);
        stock.setItem(1, stack(Items.WHEAT_SEEDS, 9));
        assertFalse(plan.commit(stock, items -> fail("Stale plan")));
        assertEquals(5, stock.getItem(0).getCount());
        stock.setItem(1, stack(Items.WHEAT_SEEDS, 8));
        assertFalse(plan.commit(stock, items -> fail("Retired plan")));
        var foreign = new SimpleContainer(stack(Items.BREAD, 5), stack(Items.WHEAT_SEEDS, 8));
        var fresh = MinecraftDailyFood.planMeal(stock, 2);
        assertFalse(fresh.commit(foreign, items -> fail("Wrong source")));
        assertFalse(fresh.commit(stock, items -> fail("Retired plan")));
    }

    @Test
    void shortageAndPublicationFailureCannotReplayThePlan() {
        var stock = new SimpleContainer(stack(Items.POTATO, 4));
        var empty = MinecraftDailyFood.planMeal(stock, 3);
        assertEquals(0, empty.consumed());
        assertTrue(empty.commit(stock, items -> fail("Zero debit must not write")));
        assertFalse(empty.commit(stock, items -> fail("Repeated zero debit")));
        stock.setItem(0, stack(Items.BREAD, 1));
        var partial = MinecraftDailyFood.planMeal(stock, 3);
        assertEquals(1, partial.consumed());
        assertThrows(IllegalStateException.class, () -> partial.commit(stock, items -> {
            throw new IllegalStateException("Publication failed");
        }));
        assertFalse(partial.commit(stock, items -> fail("Do not replay after unknown outcome")));
    }

    @Test
    void twoArrivalsAtOneStockCannotBothConsumeTheSameFood() {
        var stock = new SimpleContainer(stack(Items.BREAD, 4), stack(Items.POTATO, 4));
        var first = MinecraftDailyFood.planMeal(stock, 3);
        var staleSecond = MinecraftDailyFood.planMeal(stock, 3);
        assertEquals(3, first.consumed());
        assertTrue(first.commit(stock, items -> {
            for (int i = 0; i < items.size(); i++) stock.setItem(i, items.get(i));
        }));
        assertFalse(staleSecond.commit(stock, items -> fail("Already consumed by first arrival")));
        var second = MinecraftDailyFood.planMeal(stock, 3);
        assertEquals(1, second.consumed());
        assertTrue(second.commit(stock, items -> {
            for (int i = 0; i < items.size(); i++) stock.setItem(i, items.get(i));
        }));
        assertTrue(stock.getItem(0).isEmpty());
        assertEquals(4, stock.getItem(1).getCount());
        assertEquals(4, first.consumed() + second.consumed());
    }

    @Test
    void mealCueRepresentsActualDebitedFoodAndCannotModifyTheDebit() {
        var stock = new SimpleContainer(stack(Items.CARROT, 8), stack(Items.BREAD, 1));
        var plan = MinecraftDailyFood.planMeal(stock, 3);
        assertEquals(3, plan.consumed());
        assertTrue(plan.firstFood().is(Items.BREAD));
        assertEquals(1, plan.firstFood().getCount());
        plan.firstFood().shrink(1);
        assertEquals(1, plan.firstFood().getCount());
        assertTrue(plan.commit(stock, items -> {
            for (int i = 0; i < items.size(); i++) stock.setItem(i, items.get(i));
        }));
        assertTrue(stock.getItem(1).isEmpty());
        assertEquals(6, stock.getItem(0).getCount());
        var reserveOnly = new SimpleContainer(stack(Items.POTATO, 4));
        var empty = MinecraftDailyFood.planMeal(reserveOnly, 3);
        assertEquals(0, empty.consumed());
        assertTrue(empty.firstFood().isEmpty());
        var vegetable = MinecraftDailyFood.planMeal(stock, 3);
        assertTrue(vegetable.firstFood().is(Items.CARROT));
    }

    @Test
    void portableMealRequiresConfirmedPickupAndSurvivesRestartUntilDelivery() {
        var home = new UUID(0, 1);
        var parent = new UUID(0, 2);
        var infant = new UUID(0, 3);
        var other = new UUID(0, 4);
        var source = new BlockPoint(3, 64, 4);
        var settlement = new Settlement(home, parent, new NamespacedId("minecraft", "overworld"),
                new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(32, 80, 32)), new Revision(1));
        var ledger = new MinecraftFoodRations();
        assertTrue(ledger.enable(settlement, source));
        var stock = new SimpleContainer(stack(Items.BREAD, 1), stack(Items.CARROT, 8));
        var receipt = ledger.get(home);
        var unconfirmed = ledger.preparePickup(receipt, 1, parent, infant, MinecraftDailyFood.planMeal(stock, 3));
        assertThrows(IllegalStateException.class, unconfirmed::publish);
        assertNull(ledger.cargo(parent));
        assertEquals(1, stock.getItem(0).getCount());

        var staleDirectMeal = ledger.prepareMeal(receipt, 1, infant, 3);
        var plan = MinecraftDailyFood.planMeal(stock, 3);
        var pickup = ledger.preparePickup(receipt, 1, parent, infant, plan);
        assertThrows(IllegalArgumentException.class, () -> ledger.preparePickup(receipt, 1, other, infant, plan));
        assertTrue(plan.commit(stock, items -> {
            for (int i = 0; i < items.size(); i++) stock.setItem(i, items.get(i));
        }));
        pickup.publish();
        assertThrows(IllegalStateException.class, pickup::publish);
        assertThrows(IllegalStateException.class, staleDirectMeal::publish);
        assertEquals(List.of(new MinecraftMealCargo.Portion(MinecraftMealCargo.Food.BREAD, 1),
                new MinecraftMealCargo.Portion(MinecraftMealCargo.Food.CARROT, 2)), ledger.cargo(parent).portions());
        assertTrue(stock.getItem(0).isEmpty());
        assertEquals(6, stock.getItem(1).getCount());
        assertEquals(-1, ledger.get(home).units(infant, 1));
        assertFalse(ledger.due(ledger.get(home), 1, infant));
        assertTrue(ledger.due(ledger.get(home), 1, parent));
        assertThrows(IllegalArgumentException.class, () -> ledger.preparePickup(receipt, 1, other, infant,
                MinecraftDailyFood.planMeal(stock, 3)));
        assertThrows(IllegalArgumentException.class, () -> ledger.preparePickup(receipt, 1, parent, other,
                MinecraftDailyFood.planMeal(stock, 3)));

        assertTrue(ledger.advanceDay(2));
        var saved = MinecraftFoodRations.CODEC.encodeStart(JsonOps.INSTANCE, ledger).getOrThrow().getAsJsonObject();
        var duplicate = saved.deepCopy();
        var cargoRows = duplicate.getAsJsonArray("meal_cargo");
        cargoRows.add(cargoRows.get(0).deepCopy());
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, duplicate).error().isPresent());
        var invalidFood = saved.deepCopy();
        invalidFood.getAsJsonArray("meal_cargo").get(0).getAsJsonObject()
                .getAsJsonArray("portions").get(0).getAsJsonObject().addProperty("food", "DIAMOND");
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, invalidFood).error().isPresent());
        var missingCargo = saved.deepCopy();
        missingCargo.remove("meal_cargo");
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, missingCargo).error().isPresent());
        var restored = MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        var held = restored.cargo(parent);
        assertEquals(ledger.cargo(parent), held);
        assertEquals(3, held.units());
        assertFalse(restored.due(restored.get(home), 2, infant));
        assertThrows(IllegalArgumentException.class, () -> restored.prepareDelivery(restored.get(home), 0, held));
        assertThrows(IllegalArgumentException.class, () -> restored.prepareDelivery(restored.get(home), 2, ledger.cargo(parent)));
        var delivery = restored.prepareDelivery(restored.get(home), 2, held);
        var repeated = restored.prepareDelivery(restored.get(home), 2, held);
        delivery.publish();
        assertNull(restored.cargo(parent));
        assertEquals(3, restored.get(home).units(infant, 2));
        assertEquals(-1, restored.get(home).units(parent, 2));
        assertThrows(IllegalStateException.class, delivery::publish);
        assertThrows(IllegalStateException.class, repeated::publish);
        assertEquals(6, stock.getItem(1).getCount(), "delivery does not debit stock a second time");
    }

    @Test
    void cargoValidationRejectsInvalidFoodCountsAndSelfDelivery() {
        var home = new UUID(0, 1);
        var parent = new UUID(0, 2);
        var child = new UUID(0, 3);
        var source = new net.minecraft.core.BlockPos(3, 64, 4);
        var bread = new MinecraftMealCargo.Portion(MinecraftMealCargo.Food.BREAD, 2);
        var carrot = new MinecraftMealCargo.Portion(MinecraftMealCargo.Food.CARROT, 2);
        assertFalse(new MinecraftMealCargo(home, parent, parent, 0, source, List.of(bread)).valid());
        assertFalse(new MinecraftMealCargo(home, parent, child, -1, source, List.of(bread)).valid());
        assertFalse(new MinecraftMealCargo(home, parent, child, 0, source, List.of()).valid());
        assertFalse(new MinecraftMealCargo(home, parent, child, 0, source, List.of(bread, bread)).valid());
        assertFalse(new MinecraftMealCargo(home, parent, child, 0, source, List.of(bread, carrot)).valid());
        assertFalse(new MinecraftMealCargo(home, parent, child, 0, source,
                List.of(new MinecraftMealCargo.Portion(MinecraftMealCargo.Food.BREAD, 0))).valid());
        assertTrue(new MinecraftMealCargo(home, parent, child, 0, source, List.of(bread)).valid());
    }

    private record HeldMeal(MinecraftFoodRations ledger, UUID home, UUID parent, UUID infant,
            MinecraftMealCargo held) {}

    private static HeldMeal pickedUpMeal() {
        var home = new UUID(0, 1);
        var parent = new UUID(0, 2);
        var infant = new UUID(0, 3);
        var settlement = new Settlement(home, parent, new NamespacedId("minecraft", "overworld"),
                new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(32, 80, 32)), new Revision(1));
        var ledger = new MinecraftFoodRations();
        assertTrue(ledger.enable(settlement, new BlockPoint(3, 64, 4)));
        var stock = new SimpleContainer(stack(Items.BREAD, 1), stack(Items.CARROT, 8));
        var plan = MinecraftDailyFood.planMeal(stock, 3);
        var pickup = ledger.preparePickup(ledger.get(home), 1, parent, infant, plan);
        assertTrue(plan.commit(stock, items -> {
            for (int i = 0; i < items.size(); i++) stock.setItem(i, items.get(i));
        }));
        pickup.publish();
        return new HeldMeal(ledger, home, parent, infant, ledger.cargo(parent));
    }

    @Test
    void fullFitReturnPreservesExactFoodAndNeverCreditsNutrition() {
        var meal = pickedUpMeal();
        var ledger = meal.ledger();
        var held = meal.held();
        var stock = new SimpleContainer(stack(Items.BREAD, 63), stack(Items.CARROT, 63), ItemStack.EMPTY);
        assertEquals(List.of(held), ledger.cargoSnapshot());
        assertSame(held, ledger.visibleCargo(meal.parent(), meal.home()));
        assertNull(ledger.visibleCargo(meal.parent(), new UUID(9, 9)));
        assertNull(ledger.visibleCargo(meal.infant(), meal.home()));
        var pendingDelivery = ledger.prepareDelivery(ledger.get(meal.home()), 1, held);
        assertTrue(ledger.returnCargo(ledger.get(meal.home()), held, stock, items -> {
            for (int i = 0; i < items.size(); i++) stock.setItem(i, items.get(i));
        }, food -> stack(food.item(), 1)));
        assertEquals(64, stock.getItem(0).getCount());
        assertEquals(64, stock.getItem(1).getCount());
        assertTrue(stock.getItem(2).is(Items.CARROT));
        assertEquals(1, stock.getItem(2).getCount());
        assertNull(ledger.cargo(meal.parent()));
        assertTrue(ledger.cargoSnapshot().isEmpty());
        assertTrue(ledger.due(ledger.get(meal.home()), 1, meal.infant()));
        assertEquals(-1, ledger.get(meal.home()).units(meal.infant(), 1));
        assertThrows(IllegalStateException.class, pendingDelivery::publish);
        assertFalse(ledger.returnCargo(ledger.get(meal.home()), held, stock, items -> fail("Already returned"), food -> stack(food.item(), 1)));
        assertFalse(ledger.returnBlocked(meal.parent()));
        var saved = MinecraftFoodRations.CODEC.encodeStart(JsonOps.INSTANCE, ledger).getOrThrow();
        var restored = MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        assertNull(restored.cargo(meal.parent()));
    }

    @Test
    void insufficientReturnSpaceLeavesBothCargoAndStockUntouched() {
        var meal = pickedUpMeal();
        var ledger = meal.ledger();
        var stock = new SimpleContainer(stack(Items.BREAD, 63), stack(Items.CARROT, 63));
        assertFalse(ledger.returnCargo(ledger.get(meal.home()), meal.held(), stock,
                items -> fail("No partial return"), food -> stack(food.item(), 1)));
        assertEquals(63, stock.getItem(0).getCount());
        assertEquals(63, stock.getItem(1).getCount());
        assertSame(meal.held(), ledger.cargo(meal.parent()));
        assertFalse(ledger.returnBlocked(meal.parent()));
        assertFalse(ledger.due(ledger.get(meal.home()), 1, meal.infant()));
        assertFalse(ledger.returnCargo(ledger.get(meal.home()), meal.held(), null, items -> fail("Absent stock"), food -> stack(food.item(), 1)));
    }

    @Test
    void returnPlanRejectsChangedOrSubstitutedStockAndIsSingleUse() {
        var held = pickedUpMeal().held();
        var stock = new SimpleContainer(stack(Items.BREAD, 60), stack(Items.CARROT, 60));
        var stale = MinecraftMealReturn.prepare(stock, held, food -> stack(food.item(), 1));
        assertNotNull(stale);
        stock.setItem(1, stack(Items.CARROT, 59));
        assertFalse(stale.commit(stock, items -> fail("Changed stock")));
        stock.setItem(1, stack(Items.CARROT, 60));
        assertFalse(stale.commit(stock, items -> fail("Retired plan")));
        var foreign = new SimpleContainer(stack(Items.BREAD, 60), stack(Items.CARROT, 60));
        var plan = MinecraftMealReturn.prepare(stock, held, food -> stack(food.item(), 1));
        assertFalse(plan.commit(foreign, items -> fail("Substituted stock")));
        assertFalse(plan.commit(stock, items -> fail("Retired plan")));
        assertEquals(60, stock.getItem(0).getCount());
    }

    @Test
    void uncertainReturnQuarantinesCargoAgainstReturnAndDelivery() {
        var meal = pickedUpMeal();
        var ledger = meal.ledger();
        var receipt = ledger.get(meal.home());
        var pendingDelivery = ledger.prepareDelivery(receipt, 1, meal.held());
        var stock = new SimpleContainer(stack(Items.BREAD, 60), stack(Items.CARROT, 60));
        var failure = new IllegalStateException("Native inventory publication failed");
        assertSame(failure, assertThrows(IllegalStateException.class, () ->
                ledger.returnCargo(receipt, meal.held(), stock, items -> {
                    assertFalse(ledger.returnCargo(receipt, meal.held(), stock, ignored -> fail("Reentrant return"), food -> stack(food.item(), 1)));
                    stock.setItem(0, items.get(0));
                    throw failure;
                }, food -> stack(food.item(), 1))));
        assertSame(meal.held(), ledger.cargo(meal.parent()));
        assertTrue(ledger.returnBlocked(meal.parent()));
        assertFalse(ledger.returnCargo(receipt, meal.held(), stock, items -> fail("Uncertain return"), food -> stack(food.item(), 1)));
        assertThrows(IllegalArgumentException.class, () -> ledger.prepareDelivery(receipt, 1, meal.held()));
        assertThrows(IllegalStateException.class, pendingDelivery::publish);
        assertFalse(ledger.due(receipt, 1, meal.infant()));
        var saved = MinecraftFoodRations.CODEC.encodeStart(JsonOps.INSTANCE, ledger).getOrThrow().getAsJsonObject();
        var restored = MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        assertTrue(restored.returnBlocked(meal.parent()));
        assertNull(restored.visibleCargo(meal.parent(), meal.home()));
        var restoredHeld = restored.cargo(meal.parent());
        assertEquals(meal.held(), restoredHeld);
        assertFalse(restored.returnCargo(restored.get(meal.home()), restoredHeld, stock,
                items -> fail("Quarantined after restart"), food -> stack(food.item(), 1)));
        assertThrows(IllegalArgumentException.class,
                () -> restored.prepareDelivery(restored.get(meal.home()), 1, restoredHeld));
        var corrupt = saved.deepCopy();
        var rows = corrupt.getAsJsonArray("uncertain_returns");
        rows.add(rows.get(0).deepCopy());
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, corrupt).error().isPresent());
        var missing = saved.deepCopy();
        missing.remove("uncertain_returns");
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, missing).error().isPresent());
    }

    @Test
    void transactionalPickupRetiresKnownRefusalAndQuarantinesUncertainDebitAcrossReload() {
        var home = new UUID(0, 1);
        var parent = new UUID(0, 2);
        var infant = new UUID(0, 3);
        var other = new UUID(0, 4);
        var settlement = new Settlement(home, parent, new NamespacedId("minecraft", "overworld"),
                new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(32, 80, 32)), new Revision(1));
        var ledger = new MinecraftFoodRations();
        assertTrue(ledger.enable(settlement, new BlockPoint(3, 64, 4)));
        var receipt = ledger.get(home);
        var stock = new SimpleContainer(stack(Items.BREAD, 4));
        var stale = ledger.preparePickup(receipt, 1, parent, infant, MinecraftDailyFood.planMeal(stock, 3));
        stock.setItem(0, stack(Items.BREAD, 5));
        assertFalse(stale.transfer(stock, items -> fail("Changed stock")));
        assertNull(ledger.cargo(parent));
        assertTrue(ledger.due(receipt, 1, infant));
        assertFalse(stale.transfer(stock, items -> fail("Retired pickup")));
        var uncertain = ledger.preparePickup(receipt, 1, parent, infant, MinecraftDailyFood.planMeal(stock, 3));
        assertThrows(IllegalStateException.class, () -> uncertain.transfer(stock, items -> {
            assertTrue(ledger.returnBlocked(parent));
            assertFalse(ledger.pickupAllowed(receipt, 1, other, infant));
            stock.setItem(0, items.get(0));
            throw new IllegalStateException("Uncertain stock publication");
        }));
        assertEquals(2, stock.getItem(0).getCount());
        assertTrue(ledger.returnBlocked(parent));
        assertFalse(ledger.due(receipt, 1, infant));
        var saved = MinecraftFoodRations.CODEC.encodeStart(JsonOps.INSTANCE, ledger).getOrThrow().getAsJsonObject();
        var restored = MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        assertTrue(restored.returnBlocked(parent));
        assertNull(restored.visibleCargo(parent, home));
        assertNotNull(restored.cargo(parent));
        assertThrows(IllegalArgumentException.class,
                () -> restored.prepareDelivery(restored.get(home), 1, restored.cargo(parent)));
        assertFalse(restored.returnCargo(restored.get(home), restored.cargo(parent), stock,
                items -> fail("Quarantined pickup"), food -> stack(food.item(), 1)));
        assertEquals(-1, restored.get(home).units(infant, 1));
        var duplicate = saved.deepCopy();
        var rows = duplicate.getAsJsonArray("uncertain_pickups");
        rows.add(rows.get(0).deepCopy());
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, duplicate).error().isPresent());
        var missing = saved.deepCopy();
        missing.remove("uncertain_pickups");
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, missing).error().isPresent());
    }

    @Test
    void successfulTransactionalPickupReleasesQuarantineButNotBeneficiaryReservation() {
        var home = new UUID(0, 1);
        var parent = new UUID(0, 2);
        var infant = new UUID(0, 3);
        var settlement = new Settlement(home, parent, new NamespacedId("minecraft", "overworld"),
                new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(32, 80, 32)), new Revision(1));
        var ledger = new MinecraftFoodRations();
        assertTrue(ledger.enable(settlement, new BlockPoint(3, 64, 4)));
        var stock = new SimpleContainer(stack(Items.BREAD, 4));
        var receipt = ledger.get(home);
        var pickup = ledger.preparePickup(receipt, 1, parent, infant, MinecraftDailyFood.planMeal(stock, 3));
        assertTrue(pickup.transfer(stock, items -> stock.setItem(0, items.get(0))));
        assertFalse(ledger.returnBlocked(parent));
        assertEquals(1, stock.getItem(0).getCount());
        assertFalse(ledger.due(receipt, 1, infant));
        assertEquals(-1, receipt.units(infant, 1));
        ledger.prepareDelivery(receipt, 1, ledger.cargo(parent)).publish();
        assertEquals(3, ledger.get(home).units(infant, 1));
        assertNull(ledger.cargo(parent));
        assertFalse(pickup.transfer(stock, items -> fail("Repeated pickup")));
    }

    @Test
    void onlyConfirmedCustodyIsVisibleAfterReloadAndHandoffClearsCueSource() {
        var meal = pickedUpMeal();
        var saved = MinecraftFoodRations.CODEC.encodeStart(JsonOps.INSTANCE, meal.ledger()).getOrThrow();
        var restored = MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        var held = restored.visibleCargo(meal.parent(), meal.home());
        assertNotNull(held);
        assertEquals(meal.held(), held);
        assertEquals(MinecraftMealCargo.Food.BREAD, held.portions().getFirst().food());
        restored.prepareDelivery(restored.get(meal.home()), 1, held).publish();
        assertNull(restored.visibleCargo(meal.parent(), meal.home()));
        assertEquals(3, restored.get(meal.home()).units(meal.infant(), 1));
    }

    @Test
    void reconciliationOfUncertainReturnChangesCustodyOnlyAndRejectsStaleReviews() {
        for (var decision : MinecraftFoodRations.Reconciliation.values()) {
            var meal = pickedUpMeal();
            var ledger = meal.ledger();
            var receipt = ledger.get(meal.home());
            var stock = new SimpleContainer(stack(Items.BREAD, 60), stack(Items.CARROT, 60));
            assertNull(ledger.review(meal.parent()));
            assertFalse(ledger.reconcile(null, decision));
            assertThrows(IllegalStateException.class, () -> ledger.returnCargo(receipt, meal.held(), stock, items -> {
                assertNull(ledger.review(meal.parent()), "In-flight native publication cannot be reconciled");
                throw new IllegalStateException("unknown outcome");
            }, food -> stack(food.item(), 1)));
            var saved = MinecraftFoodRations.CODEC.encodeStart(JsonOps.INSTANCE, ledger).getOrThrow();
            var restored = MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
            var review = restored.review(meal.parent());
            assertNotNull(review);
            assertEquals(MinecraftFoodRations.Uncertainty.RETURN, review.uncertainty());
            assertFalse(restored.reconcile(ledger.review(meal.parent()), decision), "Old archive identity");
            assertFalse(restored.reconcile(new MinecraftFoodRations.Review(review.held(),
                    MinecraftFoodRations.Uncertainty.PICKUP), decision));
            assertFalse(restored.reconcile(review, null));
            restored.setDirty(false);
            assertTrue(restored.reconcile(review, decision));
            assertTrue(restored.isDirty());
            assertFalse(restored.reconcile(review, decision));
            assertNull(restored.review(meal.parent()));
            assertFalse(restored.returnBlocked(meal.parent()));
            boolean retained = decision == MinecraftFoodRations.Reconciliation.IN_CUSTODY;
            assertEquals(retained, restored.cargo(meal.parent()) != null);
            assertEquals(!retained, restored.due(restored.get(meal.home()), 1, meal.infant()));
            assertEquals(-1, restored.get(meal.home()).units(meal.infant(), 1));
            assertEquals(60, stock.getItem(0).getCount());
            assertEquals(60, stock.getItem(1).getCount());
            var after = MinecraftFoodRations.CODEC.encodeStart(JsonOps.INSTANCE, restored).getOrThrow();
            var reloaded = MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, after).getOrThrow();
            assertFalse(reloaded.returnBlocked(meal.parent()));
            assertEquals(retained, reloaded.cargo(meal.parent()) != null);
        }
    }

    @Test
    void reconciliationOfUncertainPickupDoesNotInventStockOrNutrition() {
        var home = new UUID(0, 1);
        var parent = new UUID(0, 2);
        var infant = new UUID(0, 3);
        var settlement = new Settlement(home, parent, new NamespacedId("minecraft", "overworld"),
                new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(32, 80, 32)), new Revision(1));
        for (var decision : MinecraftFoodRations.Reconciliation.values()) {
            var ledger = new MinecraftFoodRations();
            assertTrue(ledger.enable(settlement, new BlockPoint(3, 64, 4)));
            var receipt = ledger.get(home);
            var stock = new SimpleContainer(stack(Items.BREAD, 4));
            var pickup = ledger.preparePickup(receipt, 1, parent, infant, MinecraftDailyFood.planMeal(stock, 3));
            assertThrows(IllegalStateException.class, () -> pickup.transfer(stock, items -> {
                assertNull(ledger.review(parent));
                throw new IllegalStateException("uncertain native pickup");
            }));
            var review = ledger.review(parent);
            assertNotNull(review);
            assertEquals(MinecraftFoodRations.Uncertainty.PICKUP, review.uncertainty());
            assertTrue(ledger.reconcile(review, decision));
            assertFalse(ledger.reconcile(review, decision));
            assertFalse(ledger.returnBlocked(parent));
            assertEquals(decision == MinecraftFoodRations.Reconciliation.IN_CUSTODY, ledger.cargo(parent) != null);
            assertEquals(4, stock.getItem(0).getCount());
            assertEquals(-1, ledger.get(home).units(infant, 1));
        }
    }

    @Test
    void sameCargoFailingAgainRequiresNewReviewIncident() {
        var meal = pickedUpMeal();
        var ledger = meal.ledger();
        var receipt = ledger.get(meal.home());
        var stock = new SimpleContainer(stack(Items.BREAD, 60), stack(Items.CARROT, 60));
        for (int attempt = 0; attempt < 2; attempt++) {
            assertThrows(IllegalStateException.class, () -> ledger.returnCargo(receipt, meal.held(), stock,
                    items -> { throw new IllegalStateException("unknown outcome"); }, food -> stack(food.item(), 1)));
            var review = ledger.review(meal.parent());
            assertSame(review, ledger.review(meal.parent()));
            if (attempt == 0) {
                assertTrue(ledger.reconcile(review, MinecraftFoodRations.Reconciliation.IN_CUSTODY));
                assertThrows(IllegalStateException.class, () -> ledger.returnCargo(receipt, meal.held(), stock,
                        items -> { throw new IllegalStateException("new unknown outcome"); }, food -> stack(food.item(), 1)));
                var newer = ledger.review(meal.parent());
                assertNotSame(review, newer);
                assertFalse(ledger.reconcile(review, MinecraftFoodRations.Reconciliation.NOT_IN_CUSTODY));
                assertTrue(ledger.reconcile(newer, MinecraftFoodRations.Reconciliation.IN_CUSTODY));
            } else {
                assertTrue(ledger.reconcile(review, MinecraftFoodRations.Reconciliation.NOT_IN_CUSTODY));
            }
        }
        assertNull(ledger.cargo(meal.parent()));
        assertEquals(-1, receipt.units(meal.infant(), 1));
    }

    @Test
    void reassigningFoodStockPreservesCustodyDebtAndDailyEntitlement() {
        var meal = pickedUpMeal();
        var ledger = meal.ledger();
        var settlement = new Settlement(meal.home(), meal.parent(), new NamespacedId("minecraft", "overworld"),
                new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(32, 80, 32)), new Revision(1));
        ledger.prepareMeal(ledger.get(meal.home()), 1, meal.parent(), 1).publish();
        var previous = ledger.get(meal.home());
        var preparedDelivery = ledger.prepareDelivery(previous, 1, meal.held());
        var newStock = new BlockPoint(10, 64, 10);
        assertFalse(ledger.enable(settlement, new BlockPoint(33, 64, 10)));
        assertSame(previous, ledger.get(meal.home()));
        assertTrue(ledger.enable(settlement, newStock));
        assertEquals(newStock, ledger.get(meal.home()).point());
        assertEquals(2, ledger.get(meal.home()).debt(meal.parent()));
        assertFalse(ledger.due(ledger.get(meal.home()), 1, meal.parent()));
        assertFalse(ledger.due(ledger.get(meal.home()), 1, meal.infant()));
        assertSame(meal.held(), ledger.cargo(meal.parent()));
        assertThrows(IllegalStateException.class, preparedDelivery::publish);
        var saved = MinecraftFoodRations.CODEC.encodeStart(JsonOps.INSTANCE, ledger).getOrThrow();
        var restored = MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        assertEquals(newStock, restored.get(meal.home()).point());
        assertEquals(meal.held(), restored.cargo(meal.parent()));
        assertEquals(2, restored.get(meal.home()).debt(meal.parent()));
        var destination = new SimpleContainer(stack(Items.BREAD, 60), stack(Items.CARROT, 60));
        assertTrue(restored.returnCargo(restored.get(meal.home()), restored.cargo(meal.parent()),
                destination, items -> {
                    for (int i = 0; i < items.size(); i++) destination.setItem(i, items.get(i));
                }, food -> stack(food.item(), 1)));
        assertEquals(61, destination.getItem(0).getCount());
        assertEquals(62, destination.getItem(1).getCount());
        assertTrue(restored.due(restored.get(meal.home()), 1, meal.infant()));
        assertFalse(restored.due(restored.get(meal.home()), 1, meal.parent()));
    }
}
