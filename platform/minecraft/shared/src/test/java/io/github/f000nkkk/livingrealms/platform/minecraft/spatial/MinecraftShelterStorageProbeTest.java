package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageRelocation;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftShelterStorageProbeTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void nativeSlotObservationDistinguishesDamageAndNamesAndLeavesInventoryUnchanged() {
        var at = new BlockPoint(3, 64, 1);
        var site = new ShelterStorageRelocation.Site(new NamespacedId("minecraft", "chest"), new Cuboid(at, at), 6);
        var nativeInventory = new SimpleContainer(6);
        // The isolated JVM has no resource reload. Bind the real registry
        // holder to the minimal components needed by the probe fixture.
        var pickaxe = Items.DIAMOND_PICKAXE.builtInRegistryHolder();
        pickaxe.bindComponents(DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 1)
                .set(DataComponents.MAX_DAMAGE, 1561).set(DataComponents.DAMAGE, 0).build());
        var first = new ItemStack(pickaxe, 1);
        first.setDamageValue(7);
        first.set(DataComponents.CUSTOM_NAME, Component.literal("Survey pick"));
        var second = first.copy();
        second.setDamageValue(8);
        var third = first.copy();
        third.set(DataComponents.CUSTOM_NAME, Component.literal("Other pick"));
        nativeInventory.setItem(0, first);
        nativeInventory.setItem(2, second);
        nativeInventory.setItem(4, third);
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var observed = MinecraftShelterStorageProbe.contents(site, nativeInventory, registries)
                .toOptional().orElseThrow();
        for (int i : new int[]{1, 3, 5}) assertTrue(observed.slots().get(i).isNone());
        var one = observed.slots().get(0).toOptional().orElseThrow();
        var two = observed.slots().get(2).toOptional().orElseThrow();
        var three = observed.slots().get(4).toOptional().orElseThrow();
        assertEquals(new NamespacedId("minecraft", "diamond_pickaxe"), one.item());
        assertEquals(1, one.count());
        assertNotEquals(one.componentsDigest(), two.componentsDigest());
        assertNotEquals(one.componentsDigest(), three.componentsDigest());
        assertEquals(observed, MinecraftShelterStorageProbe.contents(site, nativeInventory, registries)
                .toOptional().orElseThrow());
        var encoded = MinecraftShelterStorageProbe.encodeStack(first, one, registries).toOptional().orElseThrow();
        var restored = MinecraftShelterStorageProbe.decodeStack(encoded, one, registries).toOptional().orElseThrow();
        assertTrue(ItemStack.matches(first, restored));
        assertTrue(MinecraftShelterStorageProbe.encodeStack(first, two, registries).isNone());
        assertTrue(MinecraftShelterStorageProbe.decodeStack(encoded, two, registries).isNone());
        assertTrue(MinecraftShelterStorageProbe.decodeStack(java.util.Arrays.copyOf(encoded, encoded.length + 1),
                one, registries).isNone());
        assertTrue(MinecraftShelterStorageProbe.decodeStack(new byte[]{10, 0}, one, registries).isNone());
        assertSame(first, nativeInventory.getItem(0));
        assertEquals(7, nativeInventory.getItem(0).getDamageValue());
        assertTrue(MinecraftShelterStorageProbe.contents(site, new SimpleContainer(5), registries).isNone());
    }

    @Test
    void fingerprintCanonicalizesCompoundKeysAndRejectsOversizedOrDeepComponents() {
        var first = new CompoundTag();
        first.putInt("one", 1);
        first.putString("two", "2");
        var second = new CompoundTag();
        second.putString("two", "2");
        second.putInt("one", 1);
        assertEquals(MinecraftShelterStorageProbe.fingerprint(first), MinecraftShelterStorageProbe.fingerprint(second));
        second.putString("two", "different");
        assertNotEquals(MinecraftShelterStorageProbe.fingerprint(first), MinecraftShelterStorageProbe.fingerprint(second));
        second.putByteArray("huge", new byte[70_000]);
        assertTrue(MinecraftShelterStorageProbe.fingerprint(second).isNone());
        var root = new CompoundTag();
        var inner = root;
        for (int i = 0; i < 18; i++) {
            var next = new CompoundTag();
            inner.put("child", next);
            inner = next;
        }
        assertTrue(MinecraftShelterStorageProbe.fingerprint(root).isNone());
    }
}
