package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;
import java.util.List;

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

final class MinecraftStarterToolsTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack stack(Item item, int count) {
        return new ItemStack(Holder.direct(item, DataComponentMap.builder().set(
                DataComponents.MAX_STACK_SIZE, (item == Items.WOODEN_PICKAXE || item == Items.STONE_PICKAXE || item == Items.IRON_PICKAXE) ? 1 : 64).build()), count);
    }

    private static MinecraftStarterTools.Output result() {
        return new MinecraftStarterTools.Output(stack(Items.WOODEN_PICKAXE, 1),
                stack(Items.OAK_PLANKS, 3), stack(Items.STICK, 2));
    }

    @Test
    void recipeOutputOwnsIndependentStackSnapshots() {
        var pickaxe = stack(Items.WOODEN_PICKAXE, 1);
        var planks = stack(Items.OAK_PLANKS, 3);
        var sticks = stack(Items.STICK, 2);
        var output = new MinecraftStarterTools.Output(pickaxe, planks, sticks);
        pickaxe.setCount(0);
        planks.setCount(1);
        sticks.setCount(1);
        output.pickaxe().setCount(0);
        output.planks().setCount(64);
        output.sticks().setCount(64);
        assertEquals(1, output.pickaxe().getCount());
        assertEquals(3, output.planks().getCount());
        assertEquals(2, output.sticks().getCount());
    }

    @Test
    void automaticToolDemandPreservesLogsAndSkipsExistingMiningTools() {
        assertFalse(MinecraftStarterTools.needsStarterPickaxe(null));
        var bin = new SimpleContainer(stack(Items.OAK_LOG, 3), ItemStack.EMPTY, ItemStack.EMPTY);
        assertFalse(MinecraftStarterTools.needsStarterPickaxe(bin));
        bin.setItem(1, stack(Items.OAK_LOG, 1));
        assertTrue(MinecraftStarterTools.needsStarterPickaxe(bin));
        // Tool suitability is supplied by the live MinecraftWorkTools classifier.
        // Synthetic holder fixtures lack registry-backed tool and durability components.
        assertFalse(MinecraftStarterTools.needsStarterPickaxe(bin, true));
        assertTrue(MinecraftStarterTools.needsStarterPickaxe(bin, false));
        bin.setItem(2, stack(Items.WOODEN_AXE, 1));
        assertTrue(MinecraftStarterTools.needsStarterPickaxe(bin));
        assertEquals(3, bin.getItem(0).getCount());
        assertEquals(1, bin.getItem(1).getCount());
    }

    @Test
    void processedIngredientsAreDetectedWithoutChangingStock() {
        var bin = new SimpleContainer(stack(Items.COBBLESTONE, 3),
                stack(Items.IRON_INGOT, 3), stack(Items.STICK, 2));
        var stone = MinecraftStarterTools.Tier.STONE;
        var iron = MinecraftStarterTools.Tier.IRON;
        assertTrue(MinecraftStarterTools.hasProcessedIngredients(bin, stone));
        assertTrue(MinecraftStarterTools.hasProcessedIngredients(bin, iron));
        assertFalse(MinecraftStarterTools.hasProcessedIngredients(bin, MinecraftStarterTools.Tier.WOODEN));
        assertFalse(MinecraftStarterTools.hasProcessedIngredients(null, stone));
        assertEquals(3, bin.getItem(0).getCount());
        assertEquals(3, bin.getItem(1).getCount());
        assertEquals(2, bin.getItem(2).getCount());
        bin.getItem(2).shrink(1);
        assertFalse(MinecraftStarterTools.hasProcessedIngredients(bin, stone));
        assertFalse(MinecraftStarterTools.hasProcessedIngredients(bin, iron));
    }

    @Test
    void automaticProcessedToolOrdersRequireDemandAndCurrentIngredientsButNoLogs() {
        for (var tier : List.of(MinecraftStarterTools.Tier.STONE, MinecraftStarterTools.Tier.IRON)) {
            var head = tier == MinecraftStarterTools.Tier.STONE ? Items.COBBLESTONE : Items.IRON_INGOT;
            var tool = tier == MinecraftStarterTools.Tier.STONE ? Items.STONE_PICKAXE : Items.IRON_PICKAXE;
            var bin = new SimpleContainer(stack(head, 3), stack(Items.STICK, 2));
            var output = new MinecraftStarterTools.Output(stack(tool, 1), ItemStack.EMPTY, ItemStack.EMPTY);
            var plan = MinecraftStarterTools.plan(bin, output, tier).toOptional().orElseThrow();
            assertTrue(MinecraftStarterTools.automaticPlanCurrent(bin, plan, true));
            assertFalse(MinecraftStarterTools.automaticPlanCurrent(bin, plan, false));
            assertEquals(3, bin.getItem(0).getCount());
            assertEquals(2, bin.getItem(1).getCount());
            bin.getItem(1).shrink(1);
            assertFalse(MinecraftStarterTools.automaticPlanCurrent(bin, plan, true));
        }
    }

    @Test
    void timberDemandStopsAtFourLogsOrWhenMiningToolArrives() {
        var depot = new io.github.f000nkkk.livingrealms.core.spatial.BlockPoint(0, 0, 0);
        for (int logs = 0; logs < 4; logs++) {
            var stock = new io.github.f000nkkk.livingrealms.core.knowledge.StarterWoodSearch.Stock(depot, logs, 4);
            assertTrue(MinecraftStarterTools.needsStarterLogs(stock, false));
            assertFalse(MinecraftStarterTools.needsStarterLogs(stock, true));
        }
        assertFalse(MinecraftStarterTools.needsStarterLogs(
                new io.github.f000nkkk.livingrealms.core.knowledge.StarterWoodSearch.Stock(depot, 4, 64), false));
        assertFalse(MinecraftStarterTools.needsStarterLogs(
                new io.github.f000nkkk.livingrealms.core.knowledge.StarterWoodSearch.Stock(depot, 0, 3), false));
    }

    @Test
    void automaticCraftRechecksDemandAndLogReserveBeforePublication() {
        var bin = new SimpleContainer(stack(Items.OAK_LOG, 2), stack(Items.OAK_LOG, 2),
                ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY);
        var plan = MinecraftStarterTools.plan(bin, result(), MinecraftStarterTools.Tier.WOODEN)
                .toOptional().orElseThrow();
        assertTrue(MinecraftStarterTools.automaticPlanCurrent(bin, plan, true));
        assertFalse(MinecraftStarterTools.automaticPlanCurrent(bin, plan, false));
        // The second log stack is not part of the planned ingredient consumption.
        // Another job may use it while the crafter is returning.
        bin.setItem(1, stack(Items.OAK_LOG, 1));
        assertTrue(MinecraftStarterTools.current(bin, plan));
        assertFalse(MinecraftStarterTools.automaticPlanCurrent(bin, plan, true));
        bin.setItem(1, stack(Items.OAK_LOG, 2));
        assertTrue(MinecraftStarterTools.automaticPlanCurrent(bin, plan, true));
        bin.setItem(plan.slots().getFirst().index(), ItemStack.EMPTY);
        assertFalse(MinecraftStarterTools.automaticPlanCurrent(bin, plan, true));
        assertFalse(MinecraftStarterTools.automaticPlanCurrent(null, plan, true));
    }

    @Test
    void firstPickaxeAndLeftoversArePreparedWithoutChangingTheBarrel() {
        var bin = new SimpleContainer(stack(Items.OAK_LOG, 3), ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY);
        var plan = MinecraftStarterTools.plan(bin, result(), MinecraftStarterTools.Tier.WOODEN).toOptional().orElseThrow();
        assertEquals(1, plan.slots().getFirst().after().getCount());
        assertTrue(plan.slots().get(1).after().is(Items.OAK_PLANKS));
        assertEquals(3, plan.slots().get(1).after().getCount());
        assertTrue(plan.slots().get(2).after().is(Items.STICK));
        assertEquals(2, plan.slots().get(2).after().getCount());
        assertTrue(plan.slots().getLast().after().is(Items.WOODEN_PICKAXE));
        assertEquals(3, bin.getItem(0).getCount());
        assertTrue(bin.getItem(1).isEmpty());
        assertTrue(MinecraftStarterTools.current(bin, plan));
        bin.setItem(2, stack(Items.COBBLESTONE, 2));
        assertFalse(MinecraftStarterTools.current(bin, plan));
    }

    @Test
    void reusesLogSlotsAndCoalescesLeftoversInFullBarrel() {
        var bin = new SimpleContainer(stack(Items.OAK_LOG, 6), stack(Items.OAK_PLANKS, 61),
                stack(Items.OAK_LOG, 1), stack(Items.OAK_LOG, 1), stack(Items.STICK, 63));
        var plan = MinecraftStarterTools.plan(bin, result(), MinecraftStarterTools.Tier.WOODEN).toOptional().orElseThrow();
        assertEquals(List.of(1, 2, 3, 4), plan.slots().stream().map(MinecraftStarterTools.Slot::index).toList());
        assertEquals(64, plan.slots().getFirst().after().getCount());
        assertEquals(1, plan.slots().get(1).after().getCount());
        assertTrue(plan.slots().get(1).after().is(Items.STICK));
        assertTrue(plan.slots().get(2).after().is(Items.WOODEN_PICKAXE));
        assertEquals(6, bin.getItem(0).getCount());
    }

    @Test
    void refusesMissingToolOutputBeforeAllocatingIngredients() {
        var bin = new SimpleContainer(stack(Items.OAK_LOG, 4), ItemStack.EMPTY, ItemStack.EMPTY);
        var missing = new MinecraftStarterTools.Output(ItemStack.EMPTY, stack(Items.OAK_PLANKS, 3),
                stack(Items.STICK, 2));
        assertTrue(MinecraftStarterTools.plan(bin, missing, MinecraftStarterTools.Tier.WOODEN).isNone());
        assertTrue(MinecraftStarterTools.plan(null, result(), MinecraftStarterTools.Tier.WOODEN).isNone());
        assertEquals(4, bin.getItem(0).getCount());
        assertTrue(bin.getItem(1).isEmpty());
        assertTrue(bin.getItem(2).isEmpty());
    }

    @Test
    void rejectsWrongToolTierAndMultipleToolsWithoutConsumingStock() {
        var bin = new SimpleContainer(stack(Items.OAK_LOG, 4), ItemStack.EMPTY,
                ItemStack.EMPTY, ItemStack.EMPTY);
        for (var tool : List.of(stack(Items.STONE_PICKAXE, 1),
                stack(Items.WOODEN_PICKAXE, 2), stack(Items.WOODEN_AXE, 1))) {
            var output = new MinecraftStarterTools.Output(tool,
                    stack(Items.OAK_PLANKS, 3), stack(Items.STICK, 2));
            assertTrue(MinecraftStarterTools.plan(bin, output,
                    MinecraftStarterTools.Tier.WOODEN).isNone());
        }
        assertEquals(4, bin.getItem(0).getCount());
        for (int i = 1; i < bin.getContainerSize(); i++) {
            assertTrue(bin.getItem(i).isEmpty());
        }
        assertTrue(MinecraftStarterTools.plan(bin, result(),
                MinecraftStarterTools.Tier.WOODEN).isSome());
    }

    @Test
    void refusesMissingLogsOrAnyUnstorableResult() {
        var shortage = new SimpleContainer(stack(Items.OAK_LOG, 1), ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY);
        var full = new SimpleContainer(stack(Items.OAK_LOG, 2), stack(Items.COBBLESTONE, 64));
        assertTrue(MinecraftStarterTools.plan(shortage, result(), MinecraftStarterTools.Tier.WOODEN).isNone());
        assertTrue(MinecraftStarterTools.plan(full, result(), MinecraftStarterTools.Tier.WOODEN).isNone());
        assertEquals(2, full.getItem(0).getCount());
        assertEquals(64, full.getItem(1).getCount());
    }
    @Test
    void stonePickaxeUsesExistingSticksAndNoLogsOrPlanks() {
        var bin = new SimpleContainer(stack(Items.OAK_LOG, 1), stack(Items.OAK_PLANKS, 3),
                stack(Items.COBBLESTONE, 3), stack(Items.STICK, 2), stack(Items.WOODEN_PICKAXE, 1));
        var output = new MinecraftStarterTools.Output(stack(Items.STONE_PICKAXE, 1), ItemStack.EMPTY, ItemStack.EMPTY);
        var plan = MinecraftStarterTools.plan(bin, output, MinecraftStarterTools.Tier.STONE)
                .toOptional().orElseThrow();
        assertEquals(MinecraftStarterTools.Tier.STONE, plan.tier());
        assertEquals(List.of(2, 3), plan.slots().stream().map(MinecraftStarterTools.Slot::index).toList());
        assertTrue(plan.slots().getFirst().after().is(Items.STONE_PICKAXE));
        assertTrue(plan.slots().getLast().after().isEmpty());
        assertTrue(MinecraftStarterTools.current(bin, plan));
        assertEquals(3, bin.getItem(2).getCount());
        assertEquals(2, bin.getItem(3).getCount());
        bin.getItem(2).shrink(1);
        assertFalse(MinecraftStarterTools.current(bin, plan));
        assertTrue(MinecraftStarterTools.plan(bin, output, MinecraftStarterTools.Tier.STONE).isNone());
    }

    @Test
    void ironPickaxePlanConsumesThreePlainIngotsAndTwoSticksAtomically() {
        var bin = new SimpleContainer(stack(Items.IRON_INGOT, 3), stack(Items.STICK, 2),
                stack(Items.RAW_IRON, 4), stack(Items.COBBLESTONE, 8));
        var output = new MinecraftStarterTools.Output(stack(Items.IRON_PICKAXE, 1),
                ItemStack.EMPTY, ItemStack.EMPTY);
        var plan = MinecraftStarterTools.plan(bin, output, MinecraftStarterTools.Tier.IRON)
                .toOptional().orElseThrow();

        assertEquals(MinecraftStarterTools.Tier.IRON, plan.tier());
        assertEquals(List.of(0, 1), plan.slots().stream()
                .map(MinecraftStarterTools.Slot::index).toList());
        assertTrue(plan.slots().get(0).after().is(Items.IRON_PICKAXE));
        assertEquals(1, plan.slots().get(0).after().getCount());
        assertTrue(plan.slots().get(1).after().isEmpty());
        assertTrue(MinecraftStarterTools.current(bin, plan));
        assertEquals(4, bin.getItem(2).getCount());
        assertEquals(8, bin.getItem(3).getCount());

        bin.getItem(0).shrink(1);
        assertFalse(MinecraftStarterTools.current(bin, plan));
        assertTrue(MinecraftStarterTools.plan(bin, output, MinecraftStarterTools.Tier.IRON).isNone());
    }
    @Test
    void staleCraftingPlanRejectsMissingAndNegativeSlots() {
        var bin = new SimpleContainer(stack(Items.OAK_LOG, 3), ItemStack.EMPTY,
                ItemStack.EMPTY, ItemStack.EMPTY);
        var plan = MinecraftStarterTools.plan(bin, result(), MinecraftStarterTools.Tier.WOODEN)
                .toOptional().orElseThrow();
        var smaller = new SimpleContainer(stack(Items.OAK_LOG, 3), ItemStack.EMPTY,
                ItemStack.EMPTY);
        assertFalse(MinecraftStarterTools.current(smaller, plan));
        var invalid = new MinecraftStarterTools.Plan(MinecraftStarterTools.Tier.WOODEN,
                List.of(new MinecraftStarterTools.Slot(-1, ItemStack.EMPTY, ItemStack.EMPTY)));
        assertFalse(MinecraftStarterTools.current(bin, invalid));
        assertEquals(3, smaller.getItem(0).getCount());
        assertTrue(MinecraftStarterTools.current(bin, plan));
    }

    @Test
    void approvedSnapshotsCannotBeChangedThroughMutableStacksOrList() {
        var before = stack(Items.OAK_LOG, 3);
        var after = stack(Items.OAK_LOG, 1);
        var slots = new java.util.ArrayList<MinecraftStarterTools.Slot>();
        slots.add(new MinecraftStarterTools.Slot(0, before, after));
        var plan = new MinecraftStarterTools.Plan(MinecraftStarterTools.Tier.WOODEN, slots);
        before.shrink(2);
        after.grow(5);
        slots.clear();
        var slot = plan.slots().getFirst();
        slot.before().shrink(2);
        slot.after().grow(5);
        assertEquals(3, slot.before().getCount());
        assertEquals(1, slot.after().getCount());
        assertThrows(UnsupportedOperationException.class, () -> plan.slots().clear());
        assertTrue(MinecraftStarterTools.current(
                new SimpleContainer(stack(Items.OAK_LOG, 3)), plan));
    }

    @Test
    void rejectsEmptyDuplicateAndUnorderedCraftingSlots() {
        var bin = new SimpleContainer(stack(Items.OAK_LOG, 3), ItemStack.EMPTY);
        var tier = MinecraftStarterTools.Tier.WOODEN;
        var first = new MinecraftStarterTools.Slot(0, bin.getItem(0), stack(Items.OAK_LOG, 1));
        var second = new MinecraftStarterTools.Slot(1, ItemStack.EMPTY, stack(Items.STICK, 2));
        for (var slots : List.of(List.<MinecraftStarterTools.Slot>of(),
                List.of(first, first), List.of(second, first))) {
            assertFalse(MinecraftStarterTools.current(bin, new MinecraftStarterTools.Plan(tier, slots)));
        }
        assertTrue(MinecraftStarterTools.current(bin,
                new MinecraftStarterTools.Plan(tier, List.of(first, second))));
        assertEquals(3, bin.getItem(0).getCount());
        assertTrue(bin.getItem(1).isEmpty());
    }

    @Test
    void craftingPlanRespectsContainerSpecificStackLimit() {
        var limited = new SimpleContainer(8) {
            @Override
            public int getMaxStackSize() {
                return 1;
            }
        };
        limited.setItem(0, stack(Items.OAK_LOG, 1));
        limited.setItem(1, stack(Items.OAK_LOG, 1));
        var plan = MinecraftStarterTools.plan(limited, result(), MinecraftStarterTools.Tier.WOODEN)
                .toOptional().orElseThrow();
        assertEquals(6, plan.slots().size());
        assertTrue(plan.slots().stream().allMatch(slot -> slot.after().isEmpty()
                || slot.after().getCount() <= 1));

        var tooSmall = new SimpleContainer(5) {
            @Override
            public int getMaxStackSize() {
                return 1;
            }
        };
        tooSmall.setItem(0, stack(Items.OAK_LOG, 1));
        tooSmall.setItem(1, stack(Items.OAK_LOG, 1));
        assertTrue(MinecraftStarterTools.plan(tooSmall, result(), MinecraftStarterTools.Tier.WOODEN).isNone());
    }
}
