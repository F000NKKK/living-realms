package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenWorkInventoryTest {
    private static final UUID HOME = new UUID(0, 1);
    private static final UUID RESIDENT = new UUID(0, 2);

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
    void recreatedProjectionBorrowsSameRealSlotWithoutDuplicatingCargo() {
        var inventory = new CitizenWorkInventory();
        var original = inventory.bind(RESIDENT, HOME);
        assertNotNull(original);
        original.setItem(0, stack(Items.WHEAT, 12));
        var recreated = inventory.bind(RESIDENT, HOME);
        assertSame(original, recreated);
        assertEquals(12, recreated.getItem(0).getCount());
        assertNull(inventory.bind(RESIDENT, new UUID(0, 3)));
        var other = inventory.bind(new UUID(0, 4), HOME);
        assertTrue(other.getItem(0).isEmpty());
        recreated.setItem(0, ItemStack.EMPTY);
        assertTrue(original.getItem(0).isEmpty());
    }

    @Test
    void cargoMutationMarksAuthoritativeStorageDirty() {
        var inventory = new CitizenWorkInventory();
        var cargo = inventory.bind(RESIDENT, HOME);
        assertFalse(inventory.isDirty(), "binding an empty slot must not require a save");
        cargo.setItem(0, stack(Items.WHEAT, 12));
        assertTrue(inventory.isDirty(), "deposit must require a save");
        inventory.setDirty(false);
        assertEquals(12, cargo.removeItem(0, 12).getCount());
        assertTrue(inventory.isDirty(), "withdrawal must require a save");
        assertTrue(cargo.getItem(0).isEmpty());
    }

    @Test
    void breadAndWheatCustodySurviveReloadWithoutDuplicatingSlots() {
        var inventory = new CitizenWorkInventory();
        var other = new UUID(0, 4);
        // The lightweight bootstrap does not bind item components. The
        // persisted codec needs real registered holders, not direct test holders.
        for (var item : new Item[]{Items.BREAD, Items.WHEAT, Items.RAW_IRON, Items.IRON_INGOT}) {
            var holder = item.builtInRegistryHolder();
            if (!holder.areComponentsBound()) {
                holder.bindComponents(DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 64).build());
            }
        }
        inventory.bind(RESIDENT, HOME).setItem(0, new ItemStack(Items.IRON_INGOT, 3));
        inventory.bind(other, HOME).setItem(0, new ItemStack(Items.RAW_IRON, 2));
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var ops = RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE, registries);
        var encoded = CitizenWorkInventory.CODEC.encodeStart(ops, inventory).getOrThrow();
        var restored = CitizenWorkInventory.CODEC.parse(ops, encoded).getOrThrow();
        var bread = restored.bind(RESIDENT, HOME);
        assertSame(bread, restored.bind(RESIDENT, HOME));
        assertTrue(bread.getItem(0).is(Items.IRON_INGOT));
        assertEquals(3, bread.getItem(0).getCount());
        assertTrue(restored.bind(other, HOME).getItem(0).is(Items.RAW_IRON));
        assertEquals(2, restored.bind(other, HOME).getItem(0).getCount());
        assertNull(restored.bind(RESIDENT, new UUID(0, 5)));
    }

    @Test
    void emptySlotsAreNotWrittenToTheWorldArchive() {
        var inventory = new CitizenWorkInventory();
        assertNotNull(inventory.bind(RESIDENT, HOME));
        var encoded = CitizenWorkInventory.CODEC.encodeStart(com.mojang.serialization.JsonOps.INSTANCE,
                inventory).getOrThrow().getAsJsonObject();
        assertEquals(0, encoded.getAsJsonArray("cargo").size());
        var restored = CitizenWorkInventory.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, encoded).getOrThrow();
        assertTrue(restored.bind(RESIDENT, HOME).getItem(0).isEmpty());
    }
}
