package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import java.util.UUID;

import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenPocketInventoryTest {
    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack stack(Item item, int count, int max) {
        return new ItemStack(Holder.direct(item, DataComponentMap.builder()
                .set(DataComponents.MAX_STACK_SIZE, max).build()), count);
    }

    @Test
    void multipleLooseDropsRemainSeparateAndSnapshotsDoNotAlias() {
        var pockets = new CitizenPocketInventory();
        var sticks = stack(Items.STICK, 5, 64);
        assertTrue(pockets.insert(FIRST, sticks).isEmpty());
        assertTrue(pockets.insert(FIRST, stack(Items.STICK, 2, 64)).isEmpty());
        assertTrue(pockets.insert(FIRST, stack(Items.APPLE, 3, 64)).isEmpty());
        assertTrue(pockets.insert(SECOND, stack(Items.STICK, 1, 64)).isEmpty());
        assertEquals(5, sticks.getCount());
        assertEquals(7, pockets.contents(FIRST).getFirst().getCount());
        assertTrue(pockets.contents(FIRST).get(1).is(Items.APPLE));
        assertEquals(3, pockets.contents(FIRST).get(1).getCount());
        assertEquals(1, pockets.contents(SECOND).getFirst().getCount());
        pockets.contents(FIRST).getFirst().setCount(1);
        assertEquals(7, pockets.contents(FIRST).getFirst().getCount());
    }

    @Test
    void fullInventoryLeavesAllUnacceptedItemsInTheWorld() {
        var pockets = new CitizenPocketInventory();
        for (int i = 1; i < CitizenPocketInventory.SLOTS; i++) {
            assertTrue(pockets.insert(FIRST, stack(Items.IRON_SHOVEL, 1, 1)).isEmpty());
        }
        assertTrue(pockets.insert(FIRST, stack(Items.STICK, 60, 64)).isEmpty());
        var rest = pockets.insert(FIRST, stack(Items.STICK, 10, 64));
        assertEquals(6, rest.getCount());
        assertEquals(64, pockets.contents(FIRST).getLast().getCount());
        var apple = stack(Items.APPLE, 1, 64);
        assertSame(apple, pockets.insert(FIRST, apple));
    }
}
