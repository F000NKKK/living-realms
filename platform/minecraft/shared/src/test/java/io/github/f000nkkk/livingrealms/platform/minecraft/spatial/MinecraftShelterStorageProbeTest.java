package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.nio.file.Path;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageRelocation;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageTransferJournal;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
    void journalsAnIndependentlySelectedSlotWithoutTakingAnything(@TempDir Path directory) throws Exception {
        var from = new BlockPoint(3, 64, 1);
        var to = new BlockPoint(4, 64, 1);
        var kind = new NamespacedId("minecraft", "barrel");
        var origin = new ShelterStorageRelocation.Site(kind, new Cuboid(from, from), 27);
        var destination = new ShelterStorageRelocation.Site(kind, new Cuboid(to, to), 27);
        var source = new SimpleContainer(27);
        var target = new SimpleContainer(27);
        var pickaxe = Items.DIAMOND_PICKAXE.builtInRegistryHolder();
        pickaxe.bindComponents(DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 1)
                .set(DataComponents.MAX_DAMAGE, 1561).set(DataComponents.DAMAGE, 0).build());
        var item = new ItemStack(pickaxe, 1);
        item.setDamageValue(7);
        item.set(DataComponents.CUSTOM_NAME, Component.literal("Survey pick"));
        source.setItem(5, item);
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var original = MinecraftShelterStorageProbe.contents(origin, source, registries).toOptional().orElseThrow();
        var empty = MinecraftShelterStorageProbe.contents(destination, target, registries).toOptional().orElseThrow();
        var move = ShelterStorageRelocation.prepareSlotMove(original, 5, empty, 3).toOptional().orElseThrow();
        var selected = new ShelterStorageTransferJournal.Selection(UUID.randomUUID(), new Revision(1),
                new NamespacedId("minecraft", "overworld"), 0, move);
        assertTrue(MinecraftShelterStorageProbe.prepareSlots(selected, source, source, registries).isNone());
        assertTrue(MinecraftShelterStorageProbe.prepareSlots(selected, source, new SimpleContainer(5), registries).isNone());
        target.setItem(3, item.copy());
        assertTrue(MinecraftShelterStorageProbe.prepareSlots(selected, source, target, registries).isNone());
        target.setItem(3, ItemStack.EMPTY);
        var refusing = new SimpleContainer(27) {
            @Override
            public boolean canPlaceItem(int slot, ItemStack stack) { return false; }
        };
        assertTrue(MinecraftShelterStorageProbe.prepareSlots(selected, source, refusing, registries).isNone());

        var prepared = MinecraftShelterStorageProbe.prepareSlots(selected, source, target, registries)
                .toOptional().orElseThrow();
        assertSame(item, source.getItem(5));
        assertTrue(target.getItem(3).isEmpty());
        item.setDamageValue(8);
        assertTrue(MinecraftShelterStorageProbe.prepareSlots(selected, source, target, registries).isNone());

        Path path = directory.resolve("pending.lrts");
        var durable = prepared.publish(path, ignored -> DirectorySync.Outcome.FORCED);
        var bytes = ShelterStorageTransferJournal.load(path, selected, durable.identity());
        var detached = MinecraftShelterStorageProbe.decodeStack(bytes, move.expected(), registries)
                .toOptional().orElseThrow();
        assertEquals(7, detached.getDamageValue());
        assertEquals(Component.literal("Survey pick"), detached.get(DataComponents.CUSTOM_NAME));
        assertEquals(8, source.getItem(5).getDamageValue());
        assertTrue(target.getItem(3).isEmpty());

        assertEquals(MinecraftShelterStorageProbe.TransferOutcome.NO_EFFECT,
                MinecraftShelterStorageProbe.transferSlots(selected, durable, source, target, registries));
        item.setDamageValue(7);
        // A refusal consumes this particular receipt even if the old item returns.
        assertEquals(MinecraftShelterStorageProbe.TransferOutcome.RECEIPT_CONSUMED,
                MinecraftShelterStorageProbe.transferSlots(selected, durable, source, target, registries));
        assertSame(item, source.getItem(5));
        assertTrue(target.getItem(3).isEmpty());

        assertThrows(java.io.IOException.class, () -> prepared.publish(directory.resolve("replay.lrst"),
                ignored -> DirectorySync.Outcome.FORCED));
        var renewed = MinecraftShelterStorageProbe.prepareSlots(selected, source, target, registries)
                .toOptional().orElseThrow();
        var live = renewed.publish(directory.resolve("live.lrst"), ignored -> DirectorySync.Outcome.FORCED);
        assertTrue(MinecraftShelterStorageProbe.receiptMatches(renewed, selected, live));
        assertFalse(MinecraftShelterStorageProbe.receiptMatches(renewed, selected, durable));
        assertFalse(MinecraftShelterStorageProbe.receiptMatches(prepared, selected, live));
        var stale = new ShelterStorageTransferJournal.Selection(selected.order(), new Revision(2),
                selected.dimension(), selected.ordinal(), move);
        assertEquals(MinecraftShelterStorageProbe.TransferOutcome.NO_EFFECT,
                MinecraftShelterStorageProbe.transferSlots(stale, live, source, target, registries));
        assertSame(item, source.getItem(5));
        assertEquals(MinecraftShelterStorageProbe.TransferOutcome.MOVED_IN_MEMORY,
                MinecraftShelterStorageProbe.transferSlots(selected, live, source, target, registries));
        assertTrue(source.getItem(5).isEmpty());
        assertTrue(ItemStack.matches(item, target.getItem(3)));
        assertNotSame(item, target.getItem(3));

        source.setItem(5, item);
        var faulty = new SimpleContainer(27) {
            @Override
            public void setItem(int slot, ItemStack stack) {
                super.setItem(slot, stack);
                throw new IllegalStateException("Injected failure after writing the target");
            }
        };
        var uncertain = MinecraftShelterStorageProbe.prepareSlots(selected, source, faulty, registries)
                .toOptional().orElseThrow().publish(directory.resolve("fault.lrst"), ignored -> DirectorySync.Outcome.FORCED);
        assertEquals(MinecraftShelterStorageProbe.TransferOutcome.UNCERTAIN,
                MinecraftShelterStorageProbe.transferSlots(selected, uncertain, source, faulty, registries));
        assertSame(item, source.getItem(5));
        assertTrue(ItemStack.matches(item, faulty.getItem(3)));
        assertEquals(MinecraftShelterStorageProbe.TransferOutcome.RECEIPT_CONSUMED,
                MinecraftShelterStorageProbe.transferSlots(selected, uncertain, source, new SimpleContainer(27), registries));
    }

    @Test
    void exactStorageIdentityDetectsReplacementAtTheSamePosition() {
        var at = new BlockPos(-1, 64, 0);
        var other = new BlockPos(0, 64, 0);
        var barrel = new BarrelBlockEntity(at, Blocks.BARREL.defaultBlockState());
        var replacement = new BarrelBlockEntity(at, Blocks.BARREL.defaultBlockState());
        var originalSingle = new MinecraftShelterStorageProbe.StorageIdentity(barrel, null);
        assertTrue(originalSingle.matches(new MinecraftShelterStorageProbe.StorageIdentity(barrel, null)));
        assertFalse(originalSingle.matches(new MinecraftShelterStorageProbe.StorageIdentity(replacement, null)));

        var left = new ChestBlockEntity(at, Blocks.CHEST.defaultBlockState());
        var right = new ChestBlockEntity(other, Blocks.CHEST.defaultBlockState());
        var newRight = new ChestBlockEntity(other, Blocks.CHEST.defaultBlockState());
        var originalPair = new MinecraftShelterStorageProbe.StorageIdentity(left, right);
        assertTrue(originalPair.matches(new MinecraftShelterStorageProbe.StorageIdentity(left, right)));
        assertFalse(originalPair.matches(new MinecraftShelterStorageProbe.StorageIdentity(left, newRight)));
        assertFalse(originalPair.matches(new MinecraftShelterStorageProbe.StorageIdentity(right, left)));
        assertFalse(originalPair.matches(new MinecraftShelterStorageProbe.StorageIdentity(left, null)));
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
