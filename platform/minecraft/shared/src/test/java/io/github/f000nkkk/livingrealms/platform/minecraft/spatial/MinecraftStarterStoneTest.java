package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftStarterStoneTest {
    private static final java.util.List<Holder.Reference<Item>> BOUND_DROPS = new java.util.ArrayList<>();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        // The standalone bootstrap does not load registry item components.
        // Mining admission constructs native stacks from these registered drops.
        for (var item : new Item[]{Items.COBBLESTONE, Items.COAL}) {
            var holder = item.builtInRegistryHolder();
            if (!holder.areComponentsBound()) {
                holder.bindComponents(DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 64).build());
                BOUND_DROPS.add(holder);
            }
        }
    }

    @AfterAll
    static void restoreDropComponents() {
        for (var holder : BOUND_DROPS) holder.bindComponents(null);
        BOUND_DROPS.clear();
    }

    private static ItemStack stack(Item item) {
        return new ItemStack(Holder.direct(item, DataComponentMap.builder()
                .set(DataComponents.MAX_STACK_SIZE, 1)
                .set(DataComponents.MAX_DAMAGE, 100)
                .set(DataComponents.DAMAGE, 0).build()));
    }

    @Test
    void picksTheHighestEligibleCapabilityBeforeSpeedAndCopiesTheReservedSlot() {
        var gold = stack(Items.GOLDEN_PICKAXE);
        var iron = stack(Items.IRON_PICKAXE);
        var axe = stack(Items.DIAMOND_AXE);
        var stock = new SimpleContainer(gold, iron, axe);
        var chosen = MinecraftWorkTools.best(stock, item -> item.is(Items.GOLDEN_PICKAXE)
                ? new MinecraftWorkTools.Fit(0, 12, 30)
                : item.is(Items.IRON_PICKAXE) ? new MinecraftWorkTools.Fit(2, 6, 90) : null)
                .toOptional().orElseThrow();
        assertEquals(1, chosen.index());
        assertTrue(chosen.matches(stock));
        iron.setDamageValue(2);
        assertFalse(chosen.matches(stock));
        assertEquals(0, chosen.expected().getDamageValue());
        assertFalse(chosen.matches(new SimpleContainer(1)));
    }

    @Test
    void breaksCapabilityTiesBySpeedThenRemainingDurabilityWithStableExactTies() {
        var worn = stack(Items.STONE_PICKAXE);
        worn.setDamageValue(40);
        var fresh = stack(Items.STONE_PICKAXE);
        var slow = stack(Items.WOODEN_PICKAXE);
        var stock = new SimpleContainer(worn, fresh, fresh.copy(), slow);
        var selected = MinecraftWorkTools.best(stock, item -> new MinecraftWorkTools.Fit(
                1, item.is(Items.STONE_PICKAXE) ? 4 : 2, 100 - item.getDamageValue()))
                .toOptional().orElseThrow();
        assertEquals(1, selected.index());
        assertTrue(MinecraftWorkTools.best(stock, item -> null).isNone());
    }

    @Test
    void admitsOrdinaryWearButNotOwnedCustomStacksOrExhaustedTools() {
        var plain = stack(Items.IRON_PICKAXE);
        var worn = plain.copy();
        worn.setDamageValue(10);
        assertTrue(MinecraftWorkTools.plainDurableTool(worn, plain));
        worn.set(DataComponents.CUSTOM_NAME, Component.literal("Personal pickaxe"));
        assertFalse(MinecraftWorkTools.plainDurableTool(worn, plain));
        var exhausted = plain.copy();
        exhausted.setDamageValue(100);
        assertFalse(MinecraftWorkTools.plainDurableTool(exhausted, plain));
        assertEquals(0, plain.getDamageValue());
    }

    @Test
    void bindsOrderToNativeResourceAndRefusesAnUnavailableDestination() {
        assertSame(Items.COBBLESTONE, MinecraftStarterStone.dropFor(Blocks.STONE.defaultBlockState()));
        assertSame(Items.COAL, MinecraftStarterStone.dropFor(Blocks.COAL_ORE.defaultBlockState()));
        assertSame(Items.COAL, MinecraftStarterStone.dropFor(Blocks.DEEPSLATE_COAL_ORE.defaultBlockState()));
        assertSame(Items.RAW_IRON, MinecraftStarterStone.dropFor(Blocks.IRON_ORE.defaultBlockState()));
        assertSame(Items.RAW_IRON, MinecraftStarterStone.dropFor(Blocks.DEEPSLATE_IRON_ORE.defaultBlockState()));
        assertNull(MinecraftStarterStone.dropFor(Blocks.BEDROCK.defaultBlockState()));
        var tool = stack(Items.STONE_PICKAXE);
        var stock = new SimpleContainer(tool, new ItemStack(Items.COBBLESTONE, 64));
        var order = new MinecraftStarterStone.Order(Blocks.COAL_ORE.defaultBlockState(), Items.COAL,
                new MinecraftWorkTools.Slot(0, tool.copy()));
        assertFalse(MinecraftStarterStone.current(stock, order));
        stock.setItem(1, ItemStack.EMPTY);
        assertTrue(MinecraftStarterStone.current(stock, order));
        tool.setDamageValue(1);
        assertFalse(MinecraftStarterStone.current(stock, order));
    }

    @Test
    void miningReservationUsesTheSharedExactStockCapacityPolicy() {
        var restricted = new SimpleContainer(1) {
            @Override
            public boolean canPlaceItem(int slot, ItemStack stack) {
                return false;
            }
        };
        assertFalse(MinecraftStarterStone.room(restricted, Items.COBBLESTONE));
        assertTrue(MinecraftStarterStone.room(new SimpleContainer(1), Items.COBBLESTONE));

        var full = new SimpleContainer(new ItemStack(Items.COBBLESTONE, 64));
        assertFalse(MinecraftStarterStone.room(full, Items.COBBLESTONE));
        assertFalse(MinecraftStarterStone.room(full, Items.COAL));
        full.getItem(0).shrink(1);
        assertTrue(MinecraftStarterStone.room(full, Items.COBBLESTONE));
        assertFalse(MinecraftStarterStone.room(full, Items.COAL));
        full.setItem(0, ItemStack.EMPTY);
        assertTrue(MinecraftStarterStone.room(full, Items.COAL));
    }

    @Test
    void timberCargoAcceptsOnlyAnOrdinaryBoundedBatch() {
        var logs = stack(Items.OAK_LOG);
        logs.setCount(4);
        assertTrue(MinecraftStarterWoodSurvey.oakCargo(logs));
        assertFalse(MinecraftStarterWoodSurvey.oneOakLog(logs));
        logs.setCount(6);
        assertFalse(MinecraftStarterWoodSurvey.oakCargo(logs));
        assertFalse(MinecraftStarterWoodSurvey.oakCargo(stack(Items.RAW_IRON)));
        assertFalse(MinecraftStarterWoodSurvey.oakCargo(ItemStack.EMPTY));
    }

    @Test
    void acceptsOnlyTheApprovedWorkDropAndQuantity() {
        var coal = stack(Items.COAL);
        assertTrue(MinecraftWorkCargo.ordinary(coal, Items.COAL, 1));
        assertFalse(MinecraftWorkCargo.ordinary(coal, Items.RAW_IRON, 1));
        assertFalse(MinecraftWorkCargo.ordinary(coal, Items.COAL, 2));
        coal.set(DataComponents.CUSTOM_NAME, Component.literal("Personal coal"));
        assertFalse(MinecraftWorkCargo.ordinary(coal, Items.COAL, 1));
    }

    @Test
    void workCargoIsTransferredOnceAndNotRemovedIfStockIsFull() {
        var carrier = new SimpleContainer(stack(Items.RAW_IRON));
        var stock = new SimpleContainer(stack(Items.WOODEN_PICKAXE));
        assertEquals(0, MinecraftWorkCargo.deposit(carrier, stock));
        assertTrue(carrier.getItem(0).is(Items.RAW_IRON));
        stock.setItem(0, ItemStack.EMPTY);
        assertEquals(1, MinecraftWorkCargo.deposit(carrier, stock));
        assertTrue(carrier.getItem(0).isEmpty());
        assertTrue(stock.getItem(0).is(Items.RAW_IRON));
        assertEquals(0, MinecraftWorkCargo.deposit(carrier, stock));
        assertEquals(1, stock.getItem(0).getCount());
    }
}
