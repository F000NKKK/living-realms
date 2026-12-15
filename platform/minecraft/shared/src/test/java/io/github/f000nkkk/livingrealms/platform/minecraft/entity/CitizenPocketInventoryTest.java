package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import java.util.UUID;
import java.util.List;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;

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
        for (var item : new Item[]{Items.COBBLESTONE, Items.APPLE, Items.WHEAT}) {
            var holder = item.builtInRegistryHolder();
            if (!holder.areComponentsBound()) {
                holder.bindComponents(DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 64).build());
            }
        }
    }

    private static CitizenPocketInventory roundTrip(CitizenPocketInventory pockets) {
        var ops = RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE,
                RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        var encoded = CitizenPocketInventory.CODEC.encodeStart(ops, pockets).getOrThrow();
        return CitizenPocketInventory.CODEC.parse(ops, encoded).getOrThrow();
    }

    private static ItemStack stack(Item item, int count, int max) {
        return new ItemStack(Holder.direct(item, DataComponentMap.builder()
                .set(DataComponents.MAX_STACK_SIZE, max).build()), count);
    }

    @Test
    void orphanSweepReleasesOnlyExclusiveEmptyColdCellsAndPreservesLegacyAndCargo() {
        var empty = new UUID(0, 100);
        var occupied = new UUID(0, 101);
        var foreign = new UUID(0, 102);
        var blocked = new UUID(0, 103);
        var fresh = new UUID(0, 104);
        var mixed = new UUID(0, 105);
        var pockets = new CitizenPocketInventory();
        assertTrue(pockets.reserve(FIRST, empty, List.of(0, 1)));
        assertTrue(pockets.reserve(FIRST, occupied, List.of(2, 3)));
        assertTrue(pockets.replaceClaimed(FIRST, occupied, 2, ItemStack.EMPTY, new ItemStack(Items.COBBLESTONE, 5)));
        assertTrue(pockets.reserve(FIRST, foreign, List.of(4)));
        assertTrue(pockets.reserve(SECOND, foreign, List.of(4)));
        assertTrue(pockets.reserve(FIRST, blocked, List.of(5)));
        assertTrue(pockets.reserve(FIRST, mixed, List.of(6)));
        var work = pockets.workView(FIRST, new UUID(0, 200));
        assertTrue(work.prepare());
        var restored = roundTrip(pockets);
        assertTrue(restored.reserve(FIRST, fresh, List.of(10)));
        assertTrue(restored.reserve(FIRST, mixed, List.of(11)));
        assertEquals(2, restored.recoverColdOrphans(id -> !id.equals(blocked)));
        assertFalse(restored.hasClaim(empty));
        assertTrue(restored.hasClaim(occupied));
        assertEquals(5, restored.slot(FIRST, 2).getCount());
        assertTrue(restored.hasClaim(foreign));
        assertTrue(restored.hasClaim(blocked));
        assertTrue(restored.hasClaim(fresh));
        assertTrue(restored.hasClaim(mixed));
        assertEquals(0, restored.recoverColdOrphans(id -> true));
        assertTrue(restored.hasClaim(foreign));
        assertEquals(0, restored.recoverColdOrphans(id -> true));
        assertTrue(restored.workView(FIRST, new UUID(0, 200)).prepare());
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
    void playerSizedInventoryStoresThirtySixIndependentStacksAndReloads() {
        var pockets = new CitizenPocketInventory();
        assertEquals(9, CitizenPocketInventory.HOTBAR_SLOTS);
        assertEquals(27, CitizenPocketInventory.STORAGE_SLOTS);
        assertEquals(36, CitizenPocketInventory.SLOTS);
        for (int i = 0; i < 36; i++) {
            assertTrue(pockets.insert(FIRST, new ItemStack(Items.COBBLESTONE, 64)).isEmpty());
        }
        assertEquals(36, pockets.contents(FIRST).size());
        assertEquals(2304, pockets.contents(FIRST).stream().mapToInt(ItemStack::getCount).sum());
        assertFalse(pockets.canAccept(FIRST, new ItemStack(Items.COBBLESTONE, 1)));
        assertTrue(pockets.insert(SECOND, new ItemStack(Items.COBBLESTONE, 1)).isEmpty());
        var restored = roundTrip(pockets);
        assertEquals(36, restored.contents(FIRST).size());
        assertEquals(2304, restored.contents(FIRST).stream().mapToInt(ItemStack::getCount).sum());
        assertEquals(1, restored.contents(SECOND).getFirst().getCount());
        assertFalse(restored.canAccept(FIRST, new ItemStack(Items.COBBLESTONE, 1)));
    }

    @Test
    void previousNineStackArchiveRemainsReadableWithRoomForMore() {
        var pockets = new CitizenPocketInventory();
        for (int i = 0; i < 9; i++) {
            assertTrue(pockets.insert(FIRST, new ItemStack(Items.COBBLESTONE, 64)).isEmpty());
        }
        var ops = RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE,
                RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        var legacy = CitizenPocketInventory.CODEC.encodeStart(ops, pockets).getOrThrow().getAsJsonObject();
        var row = legacy.getAsJsonArray("residents").get(0).getAsJsonObject();
        var stacks = new com.google.gson.JsonArray();
        for (var cell : row.getAsJsonArray("slots"))
            stacks.add(cell.getAsJsonObject().get("stack").deepCopy());
        row.remove("slots");
        row.add("stacks", stacks);
        var restored = CitizenPocketInventory.CODEC.parse(ops, legacy).getOrThrow();
        assertEquals(9, restored.contents(FIRST).size());
        assertTrue(restored.insert(FIRST, new ItemStack(Items.APPLE, 3)).isEmpty());
        assertEquals(10, restored.contents(FIRST).size());
    }

    @Test
    void stableSlotsSelectionAndMultipleClaimsSurviveReload() {
        var pockets = new CitizenPocketInventory();
        var order = new UUID(0, 100);
        var other = new UUID(0, 101);
        assertTrue(pockets.select(FIRST, 7));
        assertFalse(pockets.select(FIRST, 9));
        assertTrue(pockets.reserve(FIRST, order, List.of(0, 5, 35)));
        assertFalse(pockets.reserve(FIRST, other, List.of(2, 5)));
        assertTrue(pockets.claim(FIRST, 2).isEmpty());
        assertFalse(pockets.reserve(FIRST, other, List.of(2, 2)));
        assertFalse(pockets.reserve(FIRST, other, List.of(36)));
        assertTrue(pockets.insert(FIRST, new ItemStack(Items.COBBLESTONE, 64)).isEmpty());
        assertTrue(pockets.slot(FIRST, 0).isEmpty());
        assertEquals(64, pockets.slot(FIRST, 1).getCount());
        assertFalse(pockets.replaceClaimed(FIRST, other, 5, ItemStack.EMPTY, new ItemStack(Items.APPLE, 3)));
        assertTrue(pockets.replaceClaimed(FIRST, order, 5, ItemStack.EMPTY, new ItemStack(Items.APPLE, 3)));
        assertFalse(pockets.replaceClaimed(FIRST, order, 5, ItemStack.EMPTY, new ItemStack(Items.APPLE, 3)));
        assertTrue(pockets.replaceClaimed(FIRST, order, 35, ItemStack.EMPTY, new ItemStack(Items.COBBLESTONE, 4)));
        var restored = roundTrip(pockets);
        assertEquals(7, restored.selected(FIRST));
        assertEquals(0, restored.selected(SECOND));
        assertEquals(order, restored.claim(FIRST, 0).orElseThrow());
        assertTrue(restored.slot(FIRST, 0).isEmpty());
        assertEquals(3, restored.slot(FIRST, 5).getCount());
        assertEquals(4, restored.slot(FIRST, 35).getCount());
        var copy = restored.slot(FIRST, 35);
        copy.shrink(2);
        assertEquals(4, restored.slot(FIRST, 35).getCount());
        assertTrue(restored.insert(FIRST, new ItemStack(Items.APPLE, 2)).isEmpty());
        assertEquals(3, restored.slot(FIRST, 5).getCount());
        assertEquals(2, restored.slot(FIRST, 2).getCount());
        assertEquals(0, restored.release(FIRST, other));
        assertEquals(3, restored.release(FIRST, order));
        assertEquals(0, restored.release(FIRST, order));
        assertTrue(restored.claim(FIRST, 35).isEmpty());
        assertEquals(4, restored.slot(FIRST, 35).getCount());
    }

    @Test
    void batchRejectsAnyStaleOrForeignSlotBeforeMutatingTheFirst() {
        var pockets = new CitizenPocketInventory();
        var order = new UUID(0, 100);
        var other = new UUID(0, 101);
        assertTrue(pockets.reserve(FIRST, order, List.of(1, 2)));
        assertTrue(pockets.reserve(FIRST, other, List.of(3)));
        var first = new CitizenPocketInventory.Change(1, ItemStack.EMPTY, new ItemStack(Items.APPLE, 8));
        var second = new CitizenPocketInventory.Change(2, ItemStack.EMPTY, new ItemStack(Items.COBBLESTONE, 64));
        var foreign = new CitizenPocketInventory.Change(3, ItemStack.EMPTY, new ItemStack(Items.APPLE, 1));
        assertFalse(pockets.replaceClaimed(FIRST, order, List.of(first, foreign)));
        assertFalse(pockets.replaceClaimed(FIRST, order, List.of(first, first)));
        assertTrue(pockets.slot(FIRST, 1).isEmpty());
        assertTrue(pockets.slot(FIRST, 3).isEmpty());
        assertTrue(pockets.replaceClaimed(FIRST, order, List.of(first, second)));
        assertEquals(8, pockets.slot(FIRST, 1).getCount());
        assertEquals(64, pockets.slot(FIRST, 2).getCount());
        var clear = new CitizenPocketInventory.Change(1, pockets.slot(FIRST, 1), ItemStack.EMPTY);
        assertFalse(pockets.replaceClaimed(FIRST, order, List.of(clear, second)));
        assertEquals(8, pockets.slot(FIRST, 1).getCount());
        assertEquals(64, pockets.slot(FIRST, 2).getCount());
        assertFalse(pockets.replaceClaimed(FIRST, order, List.of()));
        var restored = roundTrip(pockets);
        assertEquals(8, restored.slot(FIRST, 1).getCount());
        assertEquals(64, restored.slot(FIRST, 2).getCount());
    }

    @Test
    void emptyClaimsCanReserveAllCapacityWithoutCreatingItems() {
        var pockets = new CitizenPocketInventory();
        var order = new UUID(0, 100);
        var slots = java.util.stream.IntStream.range(0, 36).boxed().toList();
        assertTrue(pockets.reserve(FIRST, order, slots));
        var item = new ItemStack(Items.APPLE, 1);
        assertFalse(pockets.canAccept(FIRST, item));
        assertSame(item, pockets.insert(FIRST, item));
        assertTrue(pockets.contents(FIRST).isEmpty());
        assertTrue(pockets.insert(SECOND, item).isEmpty());
        var restored = roundTrip(pockets);
        assertFalse(restored.canAccept(FIRST, item));
        assertEquals(36, restored.release(FIRST, order));
        assertTrue(restored.insert(FIRST, item).isEmpty());
        assertEquals(1, restored.slot(FIRST, 0).getCount());
    }

    @Test
    void legacyJobViewUsesRealMainCapacityAndRetainsCargoAfterReload() {
        var inventory = new CitizenPocketInventory();
        var home = new UUID(0, 80);
        var foreign = new UUID(0, 81);
        var work = inventory.workView(FIRST, home);
        assertTrue(work.isEmpty());
        assertTrue(work.prepare());
        work.setItem(0, new ItemStack(Items.WHEAT, 3));
        assertEquals(3, inventory.slot(FIRST, 0).getCount());
        assertTrue(inventory.claim(FIRST, 0).isPresent());
        assertTrue(inventory.insert(FIRST, new ItemStack(Items.WHEAT, 5)).isEmpty());
        assertEquals(3, work.getItem(0).getCount());
        assertEquals(5, inventory.slot(FIRST, 1).getCount());
        work.releaseEmpty();
        assertNull(inventory.workView(FIRST, foreign));
        var restored = roundTrip(inventory);
        assertNull(restored.workView(FIRST, foreign));
        var recreated = restored.workView(FIRST, home);
        assertEquals(3, recreated.getItem(0).getCount());
        assertEquals(2, recreated.removeItem(0, 2).getCount());
        assertEquals(1, restored.slot(FIRST, 0).getCount());
        assertEquals(1, recreated.removeItemNoUpdate(0).getCount());
        recreated.releaseEmpty();
        assertTrue(restored.claim(FIRST, 0).isEmpty());
        assertNotNull(restored.workView(FIRST, foreign));
        assertTrue(restored.insert(FIRST, new ItemStack(Items.APPLE, 1)).isEmpty());
        assertTrue(restored.slot(FIRST, 0).is(Items.APPLE));
    }

    @Test
    void fullMainInventoryRefusesNewWorkWithoutCreatingExtraSlot() {
        var inventory = new CitizenPocketInventory();
        var work = inventory.workView(FIRST, new UUID(0, 80));
        for (int i = 0; i < 36; i++)
            assertTrue(inventory.insert(FIRST, new ItemStack(Items.COBBLESTONE, 64)).isEmpty());
        assertFalse(work.prepare());
        assertTrue(work.isEmpty());
        assertFalse(work.canPlaceItem(0, new ItemStack(Items.WHEAT, 1)));
        assertThrows(IllegalStateException.class, () -> work.setItem(0, new ItemStack(Items.WHEAT, 1)));
        assertEquals(36, inventory.contents(FIRST).size());
        var independent = inventory.workView(SECOND, new UUID(0, 80));
        assertTrue(independent.prepare());
        independent.releaseEmpty();
        assertTrue(inventory.claim(SECOND, 0).isEmpty());
    }

    @Test
    void transportReservesLoadsAndUnloadsSeveralRealStacks() {
        var pockets = new CitizenPocketInventory();
        var order = new UUID(0, 100);
        var other = new UUID(0, 101);
        var sample = new ItemStack(Items.COBBLESTONE, 1);
        assertEquals(2304, pockets.transportRoom(FIRST, sample));
        assertTrue(pockets.insert(FIRST, new ItemStack(Items.COBBLESTONE, 5)).isEmpty());
        assertEquals(2240, pockets.transportRoom(FIRST, sample));
        assertFalse(pockets.reserveTransport(FIRST, order, sample, 2241));
        assertTrue(pockets.reserveTransport(FIRST, order, sample, 180));
        assertFalse(pockets.reserveTransport(FIRST, order, sample, 180));
        assertEquals(2048, pockets.transportRoom(FIRST, sample));
        assertTrue(pockets.reserveTransport(FIRST, other, sample, 64));
        assertTrue(pockets.transportLoad(FIRST, order, sample, 193).isEmpty());
        assertTrue(pockets.transportLoad(FIRST, order, sample, 128).isEmpty());
        var plan = pockets.transportLoad(FIRST, order, sample, 180).orElseThrow();
        assertEquals(List.of(64, 64, 52), plan.stream().map(c -> c.replacement().getCount()).toList());
        assertEquals(5, pockets.contents(FIRST).stream().mapToInt(ItemStack::getCount).sum());
        assertTrue(pockets.replaceClaimed(FIRST, order, plan));
        assertFalse(pockets.replaceClaimed(FIRST, order, plan));
        assertFalse(pockets.releaseEmptyTransport(FIRST, order));
        var restored = roundTrip(pockets);
        assertTrue(restored.transportUnload(FIRST, order, sample, 179).isEmpty());
        assertTrue(restored.transportUnload(FIRST, order, new ItemStack(Items.APPLE, 1), 180).isEmpty());
        var unload = restored.transportUnload(FIRST, order, sample, 180).orElseThrow();
        assertTrue(restored.replaceClaimed(FIRST, order, unload));
        assertFalse(restored.replaceClaimed(FIRST, order, unload));
        assertTrue(restored.releaseEmptyTransport(FIRST, order));
        assertTrue(restored.releaseEmptyTransport(FIRST, other));
        assertEquals(5, restored.contents(FIRST).stream().mapToInt(ItemStack::getCount).sum());
        assertEquals(2240, restored.transportRoom(FIRST, sample));
    }

    @Test
    void nonStackableItemsUseOneSlotEachAndOtherResidentsRemainIndependent() {
        var pockets = new CitizenPocketInventory();
        var order = new UUID(0, 100);
        var tool = stack(Items.IRON_SHOVEL, 1, 1);
        assertEquals(36, pockets.transportRoom(FIRST, tool));
        assertFalse(pockets.reserveTransport(FIRST, order, tool, 37));
        assertTrue(pockets.reserveTransport(FIRST, order, tool, 36));
        assertEquals(0, pockets.transportRoom(FIRST, tool));
        assertEquals(36, pockets.transportRoom(SECOND, tool));
        assertEquals(36, pockets.transportLoad(FIRST, order, tool, 36).orElseThrow().size());
        assertTrue(pockets.releaseEmptyTransport(FIRST, order));
    }

    private static void publishStock(net.minecraft.world.SimpleContainer stock, List<ItemStack> replacement) {
        for (int i = 0; i < replacement.size(); i++) stock.setItem(i, replacement.get(i));
    }

    @Test
    void stockTransferConservesSeveralStacksAndUnrelatedPersonalItems() {
        var pockets = new CitizenPocketInventory();
        var order = new UUID(0, 100);
        var sample = new ItemStack(Items.COBBLESTONE, 1);
        var source = new net.minecraft.world.SimpleContainer(sample.copyWithCount(64),
                sample.copyWithCount(64), sample.copyWithCount(64), new ItemStack(Items.APPLE, 7));
        var destination = new net.minecraft.world.SimpleContainer(sample.copyWithCount(60),
                ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY);
        assertTrue(pockets.insert(FIRST, sample.copyWithCount(5)).isEmpty());
        assertTrue(pockets.reserveTransport(FIRST, order, sample, 180));
        var load = ResidentStockTransfer.prepare(source, pockets, FIRST, order, sample, 180,
                ResidentStockTransfer.Direction.PICKUP).orElseThrow();
        assertEquals(64, source.getItem(0).getCount());
        assertEquals(ResidentStockTransfer.Outcome.APPLIED, load.publish(items -> publishStock(source, items)));
        assertEquals(ResidentStockTransfer.Outcome.NO_EFFECT, load.publish(items -> fail("replay")));
        assertEquals(12, source.getItem(2).getCount());
        assertEquals(7, source.getItem(3).getCount());
        assertEquals(185, pockets.contents(FIRST).stream().mapToInt(ItemStack::getCount).sum());
        var restored = roundTrip(pockets);
        var unload = ResidentStockTransfer.prepare(destination, restored, FIRST, order, sample, 180,
                ResidentStockTransfer.Direction.DEPOSIT).orElseThrow();
        assertEquals(ResidentStockTransfer.Outcome.APPLIED, unload.publish(items -> publishStock(destination, items)));
        assertEquals(240, destination.getItems().stream().mapToInt(ItemStack::getCount).sum());
        assertEquals(5, restored.contents(FIRST).stream().mapToInt(ItemStack::getCount).sum());
        assertTrue(restored.releaseEmptyTransport(FIRST, order));
    }

    @Test
    void stockTransferRefusesStaleBeforeImagesAndQuarantinesPublicationFailures() {
        var pockets = new CitizenPocketInventory();
        var order = new UUID(0, 100);
        var sample = new ItemStack(Items.COBBLESTONE, 1);
        var source = new net.minecraft.world.SimpleContainer(sample.copyWithCount(64), sample.copyWithCount(64));
        assertTrue(pockets.reserveTransport(FIRST, order, sample, 100));
        assertTrue(ResidentStockTransfer.prepare(source, pockets, FIRST, order, sample, 129,
                ResidentStockTransfer.Direction.PICKUP).isEmpty());
        var stale = ResidentStockTransfer.prepare(source, pockets, FIRST, order, sample, 100,
                ResidentStockTransfer.Direction.PICKUP).orElseThrow();
        source.getItem(1).shrink(1);
        assertEquals(ResidentStockTransfer.Outcome.NO_EFFECT, stale.publish(items -> fail("stale stock")));
        assertTrue(pockets.contents(FIRST).isEmpty());
        var fresh = ResidentStockTransfer.prepare(source, pockets, FIRST, order, sample, 100,
                ResidentStockTransfer.Direction.PICKUP).orElseThrow();
        assertEquals(ResidentStockTransfer.Outcome.UNCERTAIN, fresh.publish(items -> {
            publishStock(source, items);
            throw new IllegalStateException("publication interrupted");
        }));
        assertEquals(ResidentStockTransfer.Outcome.NO_EFFECT, fresh.publish(items -> fail("uncertain replay")));
        assertTrue(pockets.contents(FIRST).isEmpty());
        assertEquals(27, source.getItems().stream().mapToInt(ItemStack::getCount).sum());
        assertTrue(pockets.claim(FIRST, 0).isPresent());
    }

    @Test
    void confirmedNativeTransferAdvancesCoreAndReleasesClaimsOnlyAfterDelivery() {
        var pockets = new CitizenPocketInventory();
        var orders = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders();
        var order = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Order(
                new UUID(0, 100), new UUID(0, 200), new UUID(0, 300),
                new io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId("test", "world"),
                new io.github.f000nkkk.livingrealms.core.spatial.BlockPoint(0, 64, 0),
                new io.github.f000nkkk.livingrealms.core.spatial.BlockPoint(1, 64, 0),
                new io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId("minecraft", "cobblestone"),
                65, io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Priority.NORMAL);
        var sample = new ItemStack(Items.COBBLESTONE, 1);
        assertTrue(orders.submit(order));
        var ticket = orders.assign(order.id(), FIRST, 128, 128, pockets.transportRoom(FIRST, sample)).orElseThrow();
        assertTrue(pockets.reserveTransport(FIRST, order.id(), sample, 65));
        var source = new net.minecraft.world.SimpleContainer(sample.copyWithCount(64), sample.copyWithCount(64));
        var pickup = io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.PICKUP;
        var deposit = io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.DEPOSIT;
        var load = ResidentStockTransfer.prepare(source, pockets, FIRST, order.id(), sample, 65,
                ResidentStockTransfer.Direction.PICKUP).orElseThrow();
        assertEquals(io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.NativeOutcome.APPLIED,
                orders.execute(ticket, pickup, () -> ResidentStockTransfer.complete(
                        load.publish(items -> publishStock(source, items)), pockets, ticket, pickup)).orElseThrow());
        var carrying = orders.current(order.id()).orElseThrow();
        assertTrue(pockets.claim(FIRST, 0).isPresent());
        assertEquals(io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.NativeOutcome.NO_EFFECT,
                orders.execute(carrying, deposit, () -> ResidentStockTransfer.complete(
                        ResidentStockTransfer.Outcome.NO_EFFECT, pockets, carrying, deposit)).orElseThrow());
        assertSame(carrying, orders.current(order.id()).orElseThrow());
        var destination = new net.minecraft.world.SimpleContainer(2);
        var unload = ResidentStockTransfer.prepare(destination, pockets, FIRST, order.id(), sample, 65,
                ResidentStockTransfer.Direction.DEPOSIT).orElseThrow();
        assertEquals(io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.NativeOutcome.APPLIED,
                orders.execute(carrying, deposit, () -> ResidentStockTransfer.complete(
                        unload.publish(items -> publishStock(destination, items)), pockets, carrying, deposit)).orElseThrow());
        assertTrue(orders.current(order.id()).isEmpty());
        assertTrue(pockets.claim(FIRST, 0).isEmpty());
        assertEquals(65, destination.getItems().stream().mapToInt(ItemStack::getCount).sum());
    }

    @Test
    void sealedLiveDeliveryRetainsEmptyClaimsForCrashReobservation() {
        var pockets = new CitizenPocketInventory();
        var orders = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders();
        var order = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Order(
                new UUID(0, 100), new UUID(0, 200), new UUID(0, 300),
                new io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId("test", "world"),
                new io.github.f000nkkk.livingrealms.core.spatial.BlockPoint(0, 64, 0),
                new io.github.f000nkkk.livingrealms.core.spatial.BlockPoint(1, 64, 0),
                new io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId("minecraft", "cobblestone"),
                65, io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Priority.NORMAL);
        var sample = new ItemStack(Items.COBBLESTONE, 1);
        assertTrue(orders.submit(order));
        var ticket = orders.assign(order.id(), FIRST, 128, 128, pockets.transportRoom(FIRST, sample)).orElseThrow();
        assertTrue(pockets.reserveTransport(FIRST, order.id(), sample, 65));
        var source = new net.minecraft.world.SimpleContainer(sample.copyWithCount(64), sample.copyWithCount(64));
        var pickup = io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.PICKUP;
        var deposit = io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.DEPOSIT;
        var load = ResidentStockTransfer.prepare(source, pockets, FIRST, order.id(), sample, 65,
                ResidentStockTransfer.Direction.PICKUP).orElseThrow();
        assertEquals(io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.NativeOutcome.APPLIED,
                orders.executeRetainingDelivery(orders.holdPublication(ticket, pickup).orElseThrow(),
                        () -> ResidentStockTransfer.sealedOutcome(load.publish(items -> publishStock(source, items))))
                        .orElseThrow());
        var carrying = orders.current(order.id()).orElseThrow();
        var destination = new net.minecraft.world.SimpleContainer(2);
        var unload = ResidentStockTransfer.prepare(destination, pockets, FIRST, order.id(), sample, 65,
                ResidentStockTransfer.Direction.DEPOSIT).orElseThrow();
        var evidence = unload.evidence();
        var publication = orders.holdPublication(carrying, deposit).orElseThrow();
        assertEquals(io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.NativeOutcome.APPLIED,
                orders.executeRetainingDelivery(publication, () -> ResidentStockTransfer.sealedOutcome(
                        unload.publish(items -> publishStock(destination, items)))).orElseThrow());
        var confirmed = orders.current(order.id()).orElseThrow();
        assertEquals(io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Phase.DELIVERY_CONFIRMED,
                confirmed.phase());
        assertTrue(orders.ownsWorker(FIRST));
        assertTrue(pockets.claim(FIRST, 0).isPresent());
        assertTrue(pockets.claim(FIRST, 1).isPresent());
        assertEquals(65, destination.getItems().stream().mapToInt(ItemStack::getCount).sum());
        assertEquals(ResidentTransferEvidence.State.AFTER,
                evidence.observe(destination, roundTrip(pockets), FIRST, order.id()));
        var restored = io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.restore(
                orders.limits(), orders.snapshot()).orElseThrow();
        assertEquals(deposit, restored.recoverySelection(restored.current(order.id()).orElseThrow())
                .orElseThrow().transfer());
        assertTrue(orders.executeRetainingDelivery(publication, () -> fail("replay")).isEmpty());
        assertTrue(orders.holdPublication(confirmed, deposit).isEmpty());
        assertEquals(io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.NativeOutcome.UNCERTAIN,
                ResidentStockTransfer.sealedOutcome(ResidentStockTransfer.Outcome.NO_EFFECT));
    }

    @Test
    void persistedDepositCargoRequiresExactEmptyClaimsAndSurvivesForceReadback(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        var pockets = new CitizenPocketInventory();
        var sample = new ItemStack(Items.COBBLESTONE, 1);
        var order = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Order(
                new UUID(0, 100), new UUID(0, 200), new UUID(0, 300),
                new io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId("minecraft", "overworld"),
                new io.github.f000nkkk.livingrealms.core.spatial.BlockPoint(0, 64, 0),
                new io.github.f000nkkk.livingrealms.core.spatial.BlockPoint(16, 64, 0),
                new io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId("minecraft", "cobblestone"),
                65, io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Priority.NORMAL);
        var selected = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.Selection(
                order, FIRST, io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.DEPOSIT);
        assertTrue(pockets.reserveTransport(FIRST, order.id(), sample, 65));
        var source = new net.minecraft.world.SimpleContainer(sample.copyWithCount(64), sample.copyWithCount(64));
        var pickup = ResidentStockTransfer.prepare(source, pockets, FIRST, order.id(), sample, 65,
                ResidentStockTransfer.Direction.PICKUP).orElseThrow();
        assertEquals(ResidentStockTransfer.Outcome.APPLIED, pickup.publish(items -> publishStock(source, items)));
        var destination = new net.minecraft.world.SimpleContainer(27);
        var deposit = ResidentStockTransfer.prepare(destination, pockets, FIRST, order.id(), sample, 65,
                ResidentStockTransfer.Direction.DEPOSIT).orElseThrow();
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var ops = RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE, registries);
        byte[] bytes = ResidentTransferEvidence.CODEC.encodeStart(ops, deposit.evidence()).getOrThrow().toString()
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var journal = io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing.intentPath(directory, selected);
        var admission = journal.resolveSibling(journal.getFileName() + ".admission");
        var receipt = journal.resolveSibling(journal.getFileName() + ".receipt");
        io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync sync =
                ignored -> io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync.Outcome.FORCED;
        io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.seal(admission, selected, new byte[]{1}, sync);
        io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.seal(journal, selected, bytes, sync);
        io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.seal(receipt, selected,
                java.security.MessageDigest.getInstance("SHA-256").digest(bytes), sync);
        var file = net.minecraft.resources.Identifier.fromNamespaceAndPath("livingrealms", "citizen_pockets")
                .withSuffix(".dat").resolveAgainst(directory);
        java.nio.file.Files.createDirectories(file.getParent());
        int version = 5023;
        assertTrue(MinecraftSavedTransportCargo.forceDeposit(directory, version, journal, selected, registries, sync).isEmpty());
        writePocketArchive(file, version, pockets, registries);
        assertTrue(MinecraftSavedTransportCargo.forceDeposit(directory, version, journal, selected, registries, sync).isEmpty());
        assertEquals(ResidentStockTransfer.Outcome.APPLIED, deposit.publish(items -> publishStock(destination, items)));
        assertTrue(pockets.insert(FIRST, new ItemStack(Items.APPLE, 7)).isEmpty());
        writePocketArchive(file, version, pockets, registries);
        var proof = MinecraftSavedTransportCargo.forceDeposit(directory, version, journal, selected, registries, sync).orElseThrow();
        assertEquals(selected, proof.selected());
        assertEquals(io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.evidenceIdentity(bytes),
                proof.evidenceIdentity());
        assertTrue(MinecraftSavedTransportCargo.forceDeposit(directory, version + 1, journal, selected, registries, sync).isEmpty());
        assertThrows(java.io.IOException.class, () -> MinecraftSavedTransportCargo.forceDeposit(directory, version,
                journal, selected, registries,
                ignored -> io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync.Outcome.UNSUPPORTED));
        var foreign = roundTrip(pockets);
        assertFalse(foreign.reserveTransport(SECOND, order.id(), sample, 1));
        // Inject a conflicting historical claim through the raw cell fixture.
        assertTrue(foreign.reserve(SECOND, order.id(), List.of(0)));
        writePocketArchive(file, version, foreign, registries);
        assertTrue(MinecraftSavedTransportCargo.forceDeposit(directory, version, journal, selected, registries, sync).isEmpty());
        writePocketArchive(file, version, pockets, registries);
        var released = roundTrip(pockets);
        var evidence = ResidentTransferEvidence.decode(bytes, ops, selected).orElseThrow();
        assertEquals(CitizenPocketInventory.DepositClaims.HELD, evidence.depositClaims(released, selected));
        var completion = io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.sealCompletion(
                journal, selected, version, proof.evidenceIdentity(), sync);
        assertTrue(MinecraftSavedTransportCargo.forceReleasedDeposit(directory, version, journal,
                completion, registries, sync).isEmpty());
        assertFalse(evidence.releaseConfirmedDeposit(foreign, selected));
        assertEquals(CitizenPocketInventory.DepositClaims.CONFLICT, evidence.depositClaims(foreign, selected));
        assertTrue(evidence.releaseConfirmedDeposit(released, selected));
        assertTrue(evidence.releaseConfirmedDeposit(released, selected));
        assertEquals(CitizenPocketInventory.DepositClaims.RELEASED, evidence.depositClaims(released, selected));
        assertTrue(MinecraftSavedTransportCargo.forceDeposit(directory, version, journal, selected, registries, ignored -> {
            writePocketArchive(file, version, released, registries);
            return io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync.Outcome.FORCED;
        }).isEmpty());
        assertTrue(MinecraftSavedTransportCargo.forceDeposit(directory, version, journal, selected, registries, sync).isEmpty());
        var releaseProof = MinecraftSavedTransportCargo.forceReleasedDeposit(directory, version, journal,
                completion, registries, sync).orElseThrow();
        assertEquals(completion, releaseProof.completion());
        assertEquals(journal.toAbsolutePath().normalize(), releaseProof.journal());
        assertTrue(MinecraftSavedTransportCargo.forceReleasedDeposit(directory, version + 1, journal,
                completion, registries, sync).isEmpty());
        assertTrue(MinecraftSavedTransportCargo.forceReleasedDeposit(directory, version, journal,
                completion, registries, ignored -> {
                    writePocketArchive(file, version, pockets, registries);
                    return io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync.Outcome.FORCED;
                }).isEmpty());
        assertTrue(pockets.claim(FIRST, 0).isPresent());
        assertEquals(7, pockets.contents(FIRST).stream().mapToInt(ItemStack::getCount).sum());
        assertEquals(7, released.contents(FIRST).stream().mapToInt(ItemStack::getCount).sum());
    }

    @Test
    void unpublishedReservationRollbackRequiresGlobalEmptyCustody() {
        var pockets = new CitizenPocketInventory();
        var order = new UUID(0, 201);
        var other = new UUID(0, 202);
        var sample = new ItemStack(Items.WHEAT);
        assertTrue(pockets.reserveTransport(FIRST, order, sample, 65));
        assertFalse(pockets.reserveTransport(SECOND, order, sample, 1));
        assertTrue(pockets.reserveTransport(FIRST, other, sample, 1));
        assertFalse(pockets.releaseUnpublishedTransport(SECOND, order));
        assertTrue(pockets.hasClaim(order));
        assertTrue(pockets.releaseUnpublishedTransport(FIRST, order));
        assertTrue(pockets.releaseUnpublishedTransport(FIRST, order));
        assertFalse(pockets.hasClaim(order));
        assertTrue(pockets.hasClaim(other));

        assertTrue(pockets.reserveTransport(FIRST, order, sample, 65));
        assertTrue(pockets.reserve(SECOND, order, List.of(0)));
        assertFalse(pockets.releaseUnpublishedTransport(FIRST, order));
        assertTrue(pockets.hasClaim(order));
        assertEquals(1, pockets.release(SECOND, order));
        var load = pockets.transportLoad(FIRST, order, sample, 65).orElseThrow();
        assertTrue(pockets.replaceClaimed(FIRST, order, load));
        assertFalse(pockets.releaseUnpublishedTransport(FIRST, order));
        assertTrue(pockets.hasClaim(order));
        assertEquals(65, pockets.contents(FIRST).stream().mapToInt(ItemStack::getCount).sum());
    }

    @Test
    void claimIndexTracksForeignResidentsAndRebuildsFromArchive() {
        var pockets = new CitizenPocketInventory();
        var order = new UUID(0, 101);
        assertFalse(pockets.hasClaim(order));
        assertTrue(pockets.reserve(FIRST, order, List.of(0, 1)));
        assertTrue(pockets.reserve(SECOND, order, List.of(2)));
        assertTrue(pockets.hasClaim(order));
        assertFalse(pockets.exclusiveTransportClaim(FIRST, order));
        var restored = roundTrip(pockets);
        assertTrue(restored.hasClaim(order));
        assertFalse(restored.exclusiveTransportClaim(FIRST, order));
        assertEquals(1, restored.release(SECOND, order));
        assertTrue(restored.exclusiveTransportClaim(FIRST, order));
        assertTrue(restored.hasClaim(order));
        assertEquals(2, restored.release(FIRST, order));
        assertFalse(restored.hasClaim(order));
        assertFalse(roundTrip(restored).hasClaim(order));
    }

    @Test
    void depositReleaseRequiresExactEmptyClaimSetAndDoesNotTouchForeignCells() {
        var pockets = new CitizenPocketInventory();
        var order = new UUID(0, 100);
        var other = new UUID(0, 101);
        var sample = new ItemStack(Items.COBBLESTONE, 1);
        assertTrue(pockets.reserveTransport(FIRST, order, sample, 65));
        assertFalse(pockets.releaseConfirmedDeposit(FIRST, order, List.of(0)));
        assertFalse(pockets.releaseConfirmedDeposit(FIRST, order, List.of(0, 0)));
        assertEquals(CitizenPocketInventory.DepositClaims.CONFLICT, pockets.depositClaims(FIRST, order, List.of(0, 2)));
        assertTrue(pockets.claim(FIRST, 0).isPresent());
        assertTrue(pockets.claim(FIRST, 1).isPresent());
        assertTrue(pockets.reserveTransport(FIRST, other, sample, 1));
        assertTrue(pockets.releaseConfirmedDeposit(FIRST, order, List.of(0, 1)));
        assertEquals(other, pockets.claim(FIRST, 2).orElseThrow());
        assertTrue(pockets.releaseConfirmedDeposit(FIRST, order, List.of(0, 1)));
        assertTrue(pockets.insert(FIRST, sample).isEmpty());
        assertEquals(CitizenPocketInventory.DepositClaims.CONFLICT, pockets.depositClaims(FIRST, order, List.of(0, 1)));
        assertFalse(pockets.releaseConfirmedDeposit(FIRST, order, List.of(0, 1)));
        assertEquals(1, pockets.contents(FIRST).stream().mapToInt(ItemStack::getCount).sum());
        assertEquals(CitizenPocketInventory.DepositClaims.RELEASED,
                new CitizenPocketInventory().depositClaims(FIRST, order, List.of(0, 1)));
    }

    private static void writePocketArchive(java.nio.file.Path file, int version, CitizenPocketInventory pockets,
            RegistryAccess registries) throws java.io.IOException {
        var ops = RegistryOps.create(net.minecraft.nbt.NbtOps.INSTANCE, registries);
        var root = new net.minecraft.nbt.CompoundTag();
        root.putInt("DataVersion", version);
        root.put("data", CitizenPocketInventory.CODEC.encodeStart(ops, pockets).getOrThrow());
        net.minecraft.nbt.NbtIo.writeCompressed(root, file);
    }

    @Test
    void detachedTransferEvidenceSurvivesCodecAndDistinguishesBothSidesOfPublication() {
        var pockets = new CitizenPocketInventory();
        var order = new UUID(0, 100);
        var sample = new ItemStack(Items.COBBLESTONE, 1);
        var stock = new net.minecraft.world.SimpleContainer(sample.copyWithCount(64), sample.copyWithCount(64),
                new ItemStack(Items.APPLE, 7));
        assertTrue(pockets.reserveTransport(FIRST, order, sample, 100));
        var plan = ResidentStockTransfer.prepare(stock, pockets, FIRST, order, sample, 100,
                ResidentStockTransfer.Direction.PICKUP).orElseThrow();
        var ops = RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE,
                RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        var encoded = ResidentTransferEvidence.CODEC.encodeStart(ops, plan.evidence()).getOrThrow();
        var evidence = ResidentTransferEvidence.CODEC.parse(ops, encoded).getOrThrow();
        var selectedOrder = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Order(
                order, new UUID(0, 200), new UUID(0, 300),
                new io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId("minecraft", "overworld"),
                new io.github.f000nkkk.livingrealms.core.spatial.BlockPoint(0, 64, 0),
                new io.github.f000nkkk.livingrealms.core.spatial.BlockPoint(1, 64, 0),
                new io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId("minecraft", "cobblestone"),
                100, io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Priority.NORMAL);
        var pickup = io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.PICKUP;
        var deposit = io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.DEPOSIT;
        var selected = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.Selection(
                selectedOrder, FIRST, pickup);
        assertTrue(evidence.authenticates(selected));
        byte[] bytes = encoded.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(ResidentTransferEvidence.decode(bytes, ops, selected).isPresent());
        assertTrue(ResidentTransferEvidence.decode(new byte[]{1}, ops, selected).isEmpty());
        assertTrue(ResidentTransferEvidence.decode(new byte[0], ops, selected).isEmpty());
        assertTrue(ResidentTransferEvidence.decode(bytes, ops,
                new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.Selection(
                        selectedOrder, FIRST, deposit)).isEmpty());
        assertFalse(evidence.authenticates(new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.Selection(
                selectedOrder, FIRST, deposit)));
        var extra = roundTrip(pockets);
        assertTrue(extra.reserve(FIRST, order, java.util.List.of(5)));
        assertEquals(ResidentTransferEvidence.State.DIVERGED, evidence.observe(stock, extra, FIRST, order));
        assertEquals(ResidentTransferEvidence.State.BEFORE, evidence.observe(stock, pockets, FIRST, order));
        assertEquals(ResidentTransferEvidence.State.DIVERGED, evidence.observe(stock, pockets, SECOND, order));
        assertEquals(ResidentStockTransfer.Outcome.APPLIED, plan.publish(items -> {
            publishStock(stock, items);
            assertEquals(ResidentTransferEvidence.State.SPLIT, evidence.observe(stock, pockets, FIRST, order));
        }));
        assertEquals(ResidentTransferEvidence.State.AFTER, evidence.observe(stock, pockets, FIRST, order));
        assertEquals(ResidentTransferEvidence.State.AFTER, evidence.observe(stock, roundTrip(pockets), FIRST, order));
        stock.getItem(2).shrink(1);
        assertEquals(ResidentTransferEvidence.State.DIVERGED, evidence.observe(stock, pockets, FIRST, order));
        var bad = encoded.getAsJsonObject().deepCopy();
        var cargo = bad.getAsJsonArray("cargo");
        cargo.add(cargo.get(0).deepCopy());
        assertTrue(ResidentTransferEvidence.CODEC.parse(ops, bad).error().isPresent());
    }

    @Test
    void stockTransferRejectsFullDestinationAndChangedCarrierBeforeAnyWrite() {
        var pockets = new CitizenPocketInventory();
        var order = new UUID(0, 100);
        var sample = new ItemStack(Items.COBBLESTONE, 1);
        assertTrue(pockets.reserveTransport(FIRST, order, sample, 65));
        assertTrue(pockets.replaceClaimed(FIRST, order,
                pockets.transportLoad(FIRST, order, sample, 65).orElseThrow()));
        var full = new net.minecraft.world.SimpleContainer(sample.copyWithCount(64), new ItemStack(Items.APPLE, 1));
        assertTrue(ResidentStockTransfer.prepare(full, pockets, FIRST, order, sample, 65,
                ResidentStockTransfer.Direction.DEPOSIT).isEmpty());
        var destination = new net.minecraft.world.SimpleContainer(2);
        var plan = ResidentStockTransfer.prepare(destination, pockets, FIRST, order, sample, 65,
                ResidentStockTransfer.Direction.DEPOSIT).orElseThrow();
        assertTrue(pockets.replaceClaimed(FIRST, order, 1, sample, sample.copyWithCount(2)));
        assertEquals(ResidentStockTransfer.Outcome.NO_EFFECT, plan.publish(items -> fail("stale cargo")));
        assertTrue(destination.isEmpty());
        assertEquals(66, pockets.contents(FIRST).stream().mapToInt(ItemStack::getCount).sum());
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
