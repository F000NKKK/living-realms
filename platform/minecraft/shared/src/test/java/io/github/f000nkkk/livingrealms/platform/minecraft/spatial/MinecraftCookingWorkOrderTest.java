package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.function.Predicate;

import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftCookingWorkOrderTest {
    private static final Predicate<ItemStack> FUEL = stack -> stack.is(Items.COAL) || stack.is(Items.CHARCOAL);

    private static ItemStack stack(net.minecraft.world.item.Item item, int count) {
        return new ItemStack(Holder.direct(item, DataComponentMap.builder()
                .set(DataComponents.MAX_STACK_SIZE, 64).build()), count);
    }

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static MinecraftVanillaRecipes.CookingPlan recipe() {
        ResourceKey<Recipe<?>> key = ResourceKey.create(Registries.RECIPE,
                Identifier.withDefaultNamespace("livingrealms_test_cooking"));
        return new MinecraftVanillaRecipes.CookingPlan(key, stack(Items.RAW_IRON, 1),
                stack(Items.IRON_INGOT, 1), 200, 0.7f);
    }

    private static SimpleContainer station() {
        return new SimpleContainer(3);
    }

    private static MinecraftCookingWorkOrder.Plan plan(SimpleContainer station, ItemStack fuel, boolean burning) {
        return MinecraftCookingWorkOrder.plan(station, 0, 1, 2, recipe(), fuel, burning, FUEL);
    }

    @Test
    void plansInputAndFuelWithoutMutatingTheNativeStation() {
        var station = station();
        var approved = plan(station, stack(Items.COAL, 4), false);

        assertNotNull(approved);
        assertEquals(2, approved.slots().size());
        assertEquals(3, approved.guards().size());
        assertTrue(approved.guards().stream().anyMatch(slot -> slot.index() == 2
                && slot.before().isEmpty()));
        assertTrue(approved.slots().stream().anyMatch(slot -> slot.index() == 0
                && slot.after().is(Items.RAW_IRON) && slot.after().getCount() == 1));
        assertTrue(approved.slots().stream().anyMatch(slot -> slot.index() == 1
                && slot.after().is(Items.COAL) && slot.after().getCount() == 4));
        assertTrue(station.getItem(0).isEmpty());
        assertTrue(station.getItem(1).isEmpty());
        assertTrue(station.getItem(2).isEmpty());
    }

    @Test
    void burningStationDoesNotRequireOrReceiveFuel() {
        var station = station();
        var approved = plan(station, ItemStack.EMPTY, true);

        assertNotNull(approved);
        assertEquals(1, approved.slots().size());
        assertEquals(0, approved.slots().getFirst().index());
        assertTrue(station.getItem(1).isEmpty());
    }

    @Test
    void existingValidFuelIsReusedWithoutAddingAnotherStack() {
        var station = station();
        station.setItem(1, stack(Items.CHARCOAL, 3));

        var approved = plan(station, ItemStack.EMPTY, false);

        assertNotNull(approved);
        assertEquals(1, approved.slots().size());
        assertEquals(3, station.getItem(1).getCount());
    }

    @Test
    void refusesInvalidFuelOccupiedFuelSlotAndIncompatibleInputs() {
        var station = station();
        assertNull(plan(station, stack(Items.STICK, 1), false));

        station.setItem(1, stack(Items.STICK, 1));
        assertNull(plan(station, stack(Items.COAL, 1), false));

        station.setItem(1, ItemStack.EMPTY);
        station.setItem(0, stack(Items.RAW_GOLD, 1));
        assertNull(plan(station, stack(Items.COAL, 1), false));
    }

    @Test
    void refusesOutputCollisionOrOverflowBeforeTakingIngredients() {
        var station = station();
        station.setItem(2, stack(Items.GOLD_INGOT, 1));
        assertNull(plan(station, stack(Items.COAL, 1), false));

        station.setItem(2, stack(Items.IRON_INGOT, 64));
        assertNull(plan(station, stack(Items.COAL, 1), false));

        station.setItem(2, stack(Items.IRON_INGOT, 63));
        assertNotNull(plan(station, stack(Items.COAL, 1), false));
        assertEquals(63, station.getItem(2).getCount());
    }

    @Test
    void rejectsAliasedOrOutOfRangeSlotsAndOversizedFuel() {
        var station = station();
        assertNull(MinecraftCookingWorkOrder.plan(station, 0, 0, 2, recipe(),
                stack(Items.COAL, 1), false, FUEL));
        assertNull(MinecraftCookingWorkOrder.plan(station, 0, 1, 3, recipe(),
                stack(Items.COAL, 1), false, FUEL));
        assertNull(plan(station, stack(Items.COAL, 65), false));
    }

    @Test
    void revalidationRejectsAnyInputFuelOrOutputSlotChange() {
        var station = station();
        var approved = plan(station, stack(Items.COAL, 4), false);
        assertNotNull(approved);
        assertTrue(MinecraftCookingWorkOrder.current(station, approved,
                stack(Items.COAL, 4), false, FUEL));

        station.setItem(2, stack(Items.IRON_INGOT, 1));
        assertFalse(MinecraftCookingWorkOrder.current(station, approved,
                stack(Items.COAL, 4), false, FUEL));

        station.setItem(2, ItemStack.EMPTY);
        station.setItem(1, stack(Items.CHARCOAL, 1));
        assertFalse(MinecraftCookingWorkOrder.current(station, approved,
                stack(Items.COAL, 4), false, FUEL));

        station.setItem(1, ItemStack.EMPTY);
        station.setItem(0, stack(Items.RAW_GOLD, 1));
        assertFalse(MinecraftCookingWorkOrder.current(station, approved,
                stack(Items.COAL, 4), false, FUEL));
    }

    @Test
    void fuelPolicyCannotMutateStationOrOfferedStacks() {
        var station = station();
        var offered = stack(Items.COAL, 4);
        Predicate<ItemStack> destructivePolicy = stack -> {
            stack.setCount(0);
            return true;
        };

        var approved = MinecraftCookingWorkOrder.plan(station, 0, 1, 2, recipe(), offered,
                false, destructivePolicy);

        assertNotNull(approved);
        assertEquals(4, offered.getCount());
        assertTrue(station.getItem(1).isEmpty());
        assertEquals(4, approved.slots().stream().filter(slot -> slot.index() == 1)
                .findFirst().orElseThrow().after().getCount());
    }

    @Test
    void refusesCookingDeliveriesThatExceedTheStationsPerItemLimits() {
        var ore = stack(Items.RAW_IRON, 1);
        var coal = stack(Items.COAL, 4);
        var iron = stack(Items.IRON_INGOT, 1);
        var station = new SimpleContainer(3) {
            @Override
            public int getMaxStackSize(ItemStack stack) {
                if (stack.is(Items.RAW_IRON) || stack.is(Items.IRON_INGOT)) return 1;
                return stack.is(Items.COAL) ? 2 : super.getMaxStackSize(stack);
            }
        };
        assertAll(
                () -> assertNull(plan(station, coal, false), "four fuel items do not fit a two-item limit"),
                () -> {
                    station.setItem(0, ore);
                    assertNull(plan(station, ItemStack.EMPTY, true), "another ore cannot join a full input");
                },
                () -> {
                    station.setItem(0, ItemStack.EMPTY);
                    station.setItem(2, iron);
                    assertNull(plan(station, ItemStack.EMPTY, true), "the buffered recipe output cannot grow");
                });
        assertTrue(ItemStack.matches(iron, station.getItem(2)));
        assertTrue(station.getItem(0).isEmpty());
        assertTrue(station.getItem(1).isEmpty());
        station.setItem(2, ItemStack.EMPTY);
        assertNotNull(plan(station, stack(Items.COAL, 2), false), "the exact limits are admissible");
    }

    @Test
    void rejectsAPreviouslyApprovedInputWhenTheOccupiedSlotStopsAcceptingIt() {
        var blocked = new java.util.concurrent.atomic.AtomicBoolean();
        var station = new SimpleContainer(3) {
            @Override
            public boolean canPlaceItem(int slot, ItemStack stack) {
                return slot != 0 || !blocked.get();
            }
        };
        var ore = stack(Items.RAW_IRON, 1);
        station.setItem(0, ore);
        var approved = plan(station, ItemStack.EMPTY, true);
        assertNotNull(approved);
        blocked.set(true);
        assertFalse(MinecraftCookingWorkOrder.current(station, approved, ItemStack.EMPTY, true, FUEL));
        assertNull(plan(station, ItemStack.EMPTY, true));
        assertTrue(ItemStack.matches(ore, station.getItem(0)));
        assertTrue(station.getItem(1).isEmpty());
        assertTrue(station.getItem(2).isEmpty());
    }

    @Test
    void approvedSlotSnapshotsAreDefensive() {
        var before = stack(Items.RAW_IRON, 1);
        var after = stack(Items.RAW_IRON, 2);
        var slot = new MinecraftCookingWorkOrder.Slot(0, before, after);
        before.setCount(8);
        after.setCount(9);

        assertEquals(1, slot.before().getCount());
        assertEquals(2, slot.after().getCount());
        var returned = slot.after();
        returned.setCount(12);
        assertEquals(2, slot.after().getCount());
    }
}
