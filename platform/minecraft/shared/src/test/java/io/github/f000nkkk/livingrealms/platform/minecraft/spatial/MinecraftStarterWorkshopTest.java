package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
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

final class MinecraftStarterWorkshopTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack stack(Item item, int count) {
        return new ItemStack(Holder.direct(item,
                DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 64).build()), count);
    }

    @Test
    void sourceAndTargetMustShareBothChunkCoordinatesEvenWhenNegative() {
        assertTrue(MinecraftStarterWorkshop.sameChunk(new BlockPoint(-16, 63, 0), new BlockPoint(-1, 64, 15)));
        assertFalse(MinecraftStarterWorkshop.sameChunk(new BlockPoint(-16, 63, 0), new BlockPoint(-17, 64, 15)));
        assertFalse(MinecraftStarterWorkshop.sameChunk(new BlockPoint(-16, 63, 0), new BlockPoint(-1, 64, 16)));
    }

    @Test
    void exactPlainStackIsBoundAndStaleOrReplacedStockCannotBeUsed() {
        var named = stack(Items.CRAFTING_TABLE, 1);
        named.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Keep me"));
        var stock = new SimpleContainer(named, stack(Items.CRAFTING_TABLE, 2), stack(Items.OAK_LOG, 3));
        var slot = MinecraftStarterWorkshop.reserve(stock).toOptional().orElseThrow();
        assertEquals(1, slot.index());
        assertTrue(MinecraftStarterWorkshop.stillInStock(stock, slot));
        stock.getItem(1).shrink(1);
        assertFalse(MinecraftStarterWorkshop.stillInStock(stock, slot));
        stock.setItem(1, stack(Items.OAK_LOG, 2));
        assertTrue(MinecraftStarterWorkshop.reserve(stock).isNone());
        assertFalse(MinecraftStarterWorkshop.stillInStock(stock, slot));
        assertFalse(MinecraftStarterWorkshop.stillInStock(null, slot));
    }
}
