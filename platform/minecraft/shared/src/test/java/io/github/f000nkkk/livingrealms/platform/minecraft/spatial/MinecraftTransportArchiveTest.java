package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.UUID;
import com.mojang.serialization.JsonOps;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.core.settlement.ScopedWorkQuota;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftTransportArchiveTest {
    private static UUID id(int n) { return new UUID(0, n); }
    private static final ScopedWorkQuota.Limits LIMITS = new ScopedWorkQuota.Limits(10, 5, 3, 1);
    private static CitizenTransportOrders.Order order(int n) {
        return new CitizenTransportOrders.Order(id(n), id(10), id(20), new NamespacedId("minecraft", "overworld"),
                new BlockPoint(n * 2, 64, 0), new BlockPoint(n * 2 + 1, 64, 0),
                new NamespacedId("minecraft", "wheat"), 180, CitizenTransportOrders.Priority.NORMAL);
    }

    @Test
    void archiveRoundTripRetainsIndependentRecoveryDirection() {
        var orders = new CitizenTransportOrders(LIMITS);
        assertTrue(orders.submit(order(1)));
        var ticket = orders.assign(id(1), id(90), 180, 180, 180).orElseThrow();
        assertTrue(orders.holdPublication(ticket, CitizenTransportOrders.Transfer.PICKUP).isPresent());
        var archive = new MinecraftTransportArchive();
        archive.capture(orders);
        var encoded = MinecraftTransportArchive.CODEC.encodeStart(JsonOps.INSTANCE, archive).getOrThrow();
        var restored = MinecraftTransportArchive.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow()
                .restore(LIMITS).orElseThrow();
        var selection = restored.recoverySelection(restored.current(id(1)).orElseThrow()).orElseThrow();
        assertEquals(CitizenTransportOrders.Transfer.PICKUP, selection.transfer());
        assertEquals(id(90), selection.worker());
        var bad = encoded.getAsJsonObject().deepCopy();
        bad.getAsJsonArray("orders").get(0).getAsJsonObject().addProperty("uncertain_transfer", "UNKNOWN");
        assertTrue(MinecraftTransportArchive.CODEC.parse(JsonOps.INSTANCE, bad).error().isPresent());
    }

    @Test
    void archiveRoundTripRequiresConfirmedDeliveryReobservation() {
        var orders = new CitizenTransportOrders(LIMITS);
        var a = order(1);
        assertTrue(orders.submit(a));
        var worker = id(90);
        var assigned = orders.assign(a.id(), worker, 180, 180, 180).orElseThrow();
        var carrying = orders.pickedUp(assigned, 180).orElseThrow();
        var deposit = CitizenTransportOrders.Transfer.DEPOSIT;
        assertTrue(orders.abandonPublication(orders.holdPublication(carrying, deposit).orElseThrow()));
        var selected = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.Selection(
                a, worker, deposit);
        assertTrue(orders.recoverConfirmedDeposit(orders.current(a.id()).orElseThrow(), selected).isPresent());
        var archive = new MinecraftTransportArchive();
        assertTrue(archive.capture(orders));
        var encoded = MinecraftTransportArchive.CODEC.encodeStart(JsonOps.INSTANCE, archive).getOrThrow();
        var restored = MinecraftTransportArchive.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow()
                .restore(LIMITS).orElseThrow();
        var ticket = restored.current(a.id()).orElseThrow();
        assertEquals(CitizenTransportOrders.Phase.UNCERTAIN, ticket.phase());
        assertEquals(selected, restored.recoverySelection(ticket).orElseThrow());
        assertTrue(restored.ownsWorker(worker));
        assertTrue(restored.holdPublication(ticket, deposit).isEmpty());
    }

    @Test
    void archiveRoundTripRetainsOrderIdentityAndQuarantinesActiveCustody() {
        var orders = new CitizenTransportOrders(LIMITS);
        assertTrue(orders.submit(order(1)));
        assertTrue(orders.submit(order(2)));
        var ticket = orders.assign(id(1), id(90), 180, 180, 180).orElseThrow();
        assertTrue(orders.pickedUp(ticket, 180).isPresent());
        var archive = new MinecraftTransportArchive();
        assertTrue(archive.capture(orders));
        assertTrue(archive.isDirty());
        archive.setDirty(false);
        assertFalse(archive.capture(orders));
        assertFalse(archive.isDirty());
        var encoded = MinecraftTransportArchive.CODEC.encodeStart(JsonOps.INSTANCE, archive).getOrThrow();
        var restored = MinecraftTransportArchive.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assertTrue(restored.restore(row -> row.worker() == null).isEmpty());
        var domain = restored.restore(row -> row.order().kingdom().equals(id(10))).orElseThrow();
        assertEquals(LIMITS, domain.limits());
        assertTrue(restored.capture(domain));
        assertFalse(restored.capture(domain));
        assertEquals(order(1), domain.current(id(1)).orElseThrow().order());
        assertEquals(CitizenTransportOrders.Phase.UNCERTAIN, domain.current(id(1)).orElseThrow().phase());
        assertEquals(id(90), domain.current(id(1)).orElseThrow().worker());
        assertEquals(java.util.List.of(order(2)), domain.pending());
        assertTrue(domain.assign(id(2), id(90), 180, 180, 180).isEmpty());
        assertTrue(restored.restore(new ScopedWorkQuota.Limits(1, 1, 1, 1)).isEmpty());
        var bad = encoded.getAsJsonObject().deepCopy();
        bad.addProperty("version", 99);
        assertTrue(MinecraftTransportArchive.CODEC.parse(JsonOps.INSTANCE, bad).error().isPresent());
        bad = encoded.getAsJsonObject().deepCopy();
        var rows = bad.getAsJsonArray("orders");
        rows.get(0).getAsJsonObject().addProperty("phase", "UNKNOWN");
        assertTrue(MinecraftTransportArchive.CODEC.parse(JsonOps.INSTANCE, bad).error().isPresent());
        bad = encoded.getAsJsonObject().deepCopy();
        rows = bad.getAsJsonArray("orders");
        rows.add(rows.get(0).deepCopy());
        assertTrue(MinecraftTransportArchive.CODEC.parse(JsonOps.INSTANCE, bad).error().isPresent());
    }
}
