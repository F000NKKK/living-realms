package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftTransportRetirementLaneTest {
    private static final int VERSION = 5023;
    private static final long BYTES = MinecraftTransportRetirementLane.RESERVATION_BYTES;
    private static final DirectorySync SYNC = ignored -> DirectorySync.Outcome.FORCED;

    @TempDir Path root;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static RegistryAccess registries() {
        return RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    private static final class Lease implements MinecraftTransportRetirementLane.SaveLease {
        boolean authorized = true;
        int closes;
        @Override public boolean isCurrent() { return authorized && closes == 0; }
        @Override public void close() { closes++; }
    }

    private CitizenTransportOrders domain() {
        var order = new CitizenTransportOrders.Order(new UUID(0, 1), new UUID(0, 2), new UUID(0, 3),
                new NamespacedId("minecraft", "overworld"), new BlockPoint(0, 64, 0), new BlockPoint(16, 64, 0),
                new NamespacedId("minecraft", "wheat"), 1, CitizenTransportOrders.Priority.NORMAL);
        return CitizenTransportOrders.restore(CitizenTransportOrders.DEFAULT_LIMITS, List.of(
                new CitizenTransportOrders.SavedOrder(order, new UUID(0, 4),
                        CitizenTransportOrders.Phase.RELEASE_CONFIRMED))).orElseThrow();
    }

    private MinecraftTransportRetirement retirement(CitizenTransportOrders orders) {
        return MinecraftTransportRetirement.begin(root, root, VERSION, orders,
                orders.current(new UUID(0, 1)).orElseThrow(), registries()).orElseThrow();
    }

    private void save(CitizenTransportOrders orders) throws IOException {
        var archive = new MinecraftTransportArchive();
        archive.capture(orders);
        var file = Identifier.fromNamespaceAndPath("livingrealms", "transport_orders")
                .withSuffix(".dat").resolveAgainst(root);
        Files.createDirectories(file.getParent());
        var tag = new CompoundTag();
        tag.putInt("DataVersion", VERSION);
        tag.put("data", MinecraftTransportArchive.CODEC.encodeStart(NbtOps.INSTANCE, archive).getOrThrow());
        NbtIo.writeCompressed(tag, file);
        writePockets();
    }

    private void writePockets() throws IOException {
        var file = Identifier.fromNamespaceAndPath("livingrealms", "citizen_pockets")
                .withSuffix(".dat").resolveAgainst(root);
        Files.createDirectories(file.getParent());
        var rootTag = new CompoundTag();
        rootTag.putInt("DataVersion", VERSION);
        var data = new CompoundTag();
        var residents = new ListTag();
        data.put("residents", residents);
        rootTag.put("data", data);
        NbtIo.writeCompressed(rootTag, file);
    }

    private static void drain(ArrayDeque<Runnable> tasks) {
        while (!tasks.isEmpty()) {
            tasks.removeFirst().run();
        }
    }

    @Test
    void refusesWithoutMemoryOrWhenBusyAndRetiresOnlyOnOwnerPoll() throws IOException {
        var orders = domain();
        save(orders);
        var budget = new MemoryBudget(BYTES);
        var tasks = new ArrayDeque<Runnable>();
        var lease = new Lease();
        var refused = new Lease();
        var retirement = retirement(orders);
        try (var lane = new MinecraftTransportRetirementLane(orders, budget, SYNC, tasks::add)) {
            try {
                var blocker = budget.reserve(1).ok().toOptional().orElseThrow();
                try {
                    assertFalse(lane.tryStart(retirement, refused));
                    assertEquals(0, refused.closes);
                } finally {
                    blocker.close();
                }
                assertTrue(lane.tryStart(retirement, lease));
                assertFalse(lane.tryStart(retirement, refused));
                assertEquals(0, refused.closes);
                assertEquals(BYTES, budget.reservedBytes());
                assertEquals(MinecraftTransportRetirementLane.Status.WAITING, lane.poll().status());
                drain(tasks);
                assertTrue(orders.ownsWorker(new UUID(0, 4)));
                assertEquals(0, lease.closes);
                assertEquals(MinecraftTransportRetirementLane.Status.RETIRED, lane.poll().status());
                assertFalse(orders.ownsWorker(new UUID(0, 4)));
                assertEquals(1, lease.closes);
                assertEquals(0, budget.reservedBytes());
                assertEquals(MinecraftTransportRetirementLane.Status.IDLE, lane.poll().status());
            } finally {
                drain(tasks);
            }
        }
    }

    @Test
    void staleAuthorizationDrainsWithoutRetirementAndCanRetry() throws IOException {
        var orders = domain();
        save(orders);
        var budget = new MemoryBudget(BYTES);
        var tasks = new ArrayDeque<Runnable>();
        var lease = new Lease();
        try (var lane = new MinecraftTransportRetirementLane(orders, budget, SYNC, tasks::add)) {
            try {
                assertTrue(lane.tryStart(retirement(orders), lease));
                lease.authorized = false;
                assertEquals(MinecraftTransportRetirementLane.Status.WAITING, lane.poll().status());
                assertEquals(BYTES, budget.reservedBytes());
                assertEquals(0, lease.closes);
                drain(tasks);
                assertEquals(MinecraftTransportRetirementLane.Status.STALE, lane.poll().status());
                assertTrue(orders.ownsWorker(new UUID(0, 4)));
                assertEquals(1, lease.closes);
                assertEquals(0, budget.reservedBytes());
                assertTrue(lane.tryStart(retirement(orders), new Lease()));
                drain(tasks);
                assertEquals(MinecraftTransportRetirementLane.Status.RETIRED, lane.poll().status());
            } finally {
                drain(tasks);
            }
        }
    }

    @Test
    void missingInventoryArchivePreventsRetirementUntilItIsPersisted() throws IOException {
        var orders = domain();
        save(orders);
        var file = Identifier.fromNamespaceAndPath("livingrealms", "citizen_pockets")
                .withSuffix(".dat").resolveAgainst(root);
        Files.delete(file);
        var tasks = new ArrayDeque<Runnable>();
        var budget = new MemoryBudget(BYTES);
        try (var lane = new MinecraftTransportRetirementLane(orders, budget, SYNC, tasks::add)) {
            try {
                assertTrue(lane.tryStart(retirement(orders), new Lease()));
                drain(tasks);
                assertEquals(MinecraftTransportRetirementLane.Status.RETRY, lane.poll().status());
                assertTrue(orders.ownsWorker(new UUID(0, 4)));
                assertEquals(0, budget.reservedBytes());
                writePockets();
                assertTrue(lane.tryStart(retirement(orders), new Lease()));
                drain(tasks);
                assertEquals(MinecraftTransportRetirementLane.Status.RETIRED, lane.poll().status());
            } finally {
                drain(tasks);
            }
        }
    }

    @Test
    void failedForceAndShutdownRetainLogicalAssignment() throws IOException {
        var orders = domain();
        save(orders);
        var budget = new MemoryBudget(BYTES);
        var tasks = new ArrayDeque<Runnable>();
        var lease = new Lease();
        try (var lane = new MinecraftTransportRetirementLane(orders, budget,
                ignored -> DirectorySync.Outcome.UNSUPPORTED, tasks::add)) {
            try {
                assertTrue(lane.tryStart(retirement(orders), lease));
                drain(tasks);
                var outcome = lane.poll();
                assertEquals(MinecraftTransportRetirementLane.Status.FAILED, outcome.status());
                assertTrue(outcome.failure().isPresent());
                assertEquals(1, lease.closes);
                assertEquals(0, budget.reservedBytes());
                assertTrue(orders.ownsWorker(new UUID(0, 4)));
            } finally {
                drain(tasks);
            }
        }
        var shutdown = new Lease();
        try (var lane = new MinecraftTransportRetirementLane(orders, budget, SYNC, tasks::add)) {
            try {
                assertTrue(lane.tryStart(retirement(orders), shutdown));
            } finally {
                drain(tasks);
            }
        }
        assertEquals(1, shutdown.closes);
        assertEquals(0, budget.reservedBytes());
        assertTrue(orders.ownsWorker(new UUID(0, 4)));
    }
}
