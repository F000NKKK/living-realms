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
        return new MinecraftVanillaRecipes.CookingPlan(key, new ItemStack(Items.RAW_IRON),
                new ItemStack(Items.IRON_INGOT), 200, 0.7f);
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
        var approved = plan(station, new ItemStack(Items.COAL, 4), false);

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
        station.setItem(1, new ItemStack(Items.CHARCOAL, 3));

        var approved = plan(station, ItemStack.EMPTY, false);

        assertNotNull(approved);
        assertEquals(1, approved.slots().size());
        assertEquals(3, station.getItem(1).getCount());
    }

    @Test
    void refusesInvalidFuelOccupiedFuelSlotAndIncompatibleInputs() {
        var station = station();
        assertNull(plan(station, new ItemStack(Items.STICK), false));

        station.setItem(1, new ItemStack(Items.STICK));
        assertNull(plan(station, new ItemStack(Items.COAL), false));

        station.setItem(1, ItemStack.EMPTY);
        station.setItem(0, new ItemStack(Items.RAW_GOLD));
        assertNull(plan(station, new ItemStack(Items.COAL), false));
    }

    @Test
    void refusesOutputCollisionOrOverflowBeforeTakingIngredients() {
        var station = station();
        station.setItem(2, new ItemStack(Items.GOLD_INGOT));
        assertNull(plan(station, new ItemStack(Items.COAL), false));

        station.setItem(2, new ItemStack(Items.IRON_INGOT, 64));
        assertNull(plan(station, new ItemStack(Items.COAL), false));

        station.setItem(2, new ItemStack(Items.IRON_INGOT, 63));
        assertNotNull(plan(station, new ItemStack(Items.COAL), false));
        assertEquals(63, station.getItem(2).getCount());
    }

    @Test
    void rejectsAliasedOrOutOfRangeSlotsAndOversizedFuel() {
        var station = station();
        assertNull(MinecraftCookingWorkOrder.plan(station, 0, 0, 2, recipe(),
                new ItemStack(Items.COAL), false, FUEL));
        assertNull(MinecraftCookingWorkOrder.plan(station, 0, 1, 3, recipe(),
                new ItemStack(Items.COAL), false, FUEL));
        assertNull(plan(station, new ItemStack(Items.COAL, 65), false));
    }

    @Test
    void revalidationRejectsAnyInputFuelOrOutputSlotChange() {
        var station = station();
        var approved = plan(station, new ItemStack(Items.COAL, 4), false);
        assertNotNull(approved);
        assertTrue(MinecraftCookingWorkOrder.current(station, approved,
                new ItemStack(Items.COAL, 4), false, FUEL));

        station.setItem(2, new ItemStack(Items.IRON_INGOT));
        assertFalse(MinecraftCookingWorkOrder.current(station, approved,
                new ItemStack(Items.COAL, 4), false, FUEL));

        station.setItem(2, ItemStack.EMPTY);
        station.setItem(1, new ItemStack(Items.CHARCOAL));
        assertFalse(MinecraftCookingWorkOrder.current(station, approved,
                new ItemStack(Items.COAL, 4), false, FUEL));

        station.setItem(1, ItemStack.EMPTY);
        station.setItem(0, new ItemStack(Items.RAW_GOLD));
        assertFalse(MinecraftCookingWorkOrder.current(station, approved,
                new ItemStack(Items.COAL, 4), false, FUEL));
    }

    @Test
    void fuelPolicyCannotMutateStationOrOfferedStacks() {
        var station = station();
        var offered = new ItemStack(Items.COAL, 4);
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
    void approvedSlotSnapshotsAreDefensive() {
        var before = new ItemStack(Items.RAW_IRON);
        var after = new ItemStack(Items.RAW_IRON, 2);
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
