package io.github.f000nkkk.livingrealms.core.settlement;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.UUID;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenTransportSealingTest {
    @TempDir Path root;
    private static UUID id(int n) { return new UUID(0, n); }
    private static CitizenTransportJournal.Selection selection(int n, int kingdom, int settlement, int worker) {
        return new CitizenTransportJournal.Selection(new CitizenTransportOrders.Order(id(n), id(kingdom), id(settlement),
                new NamespacedId("minecraft", "overworld"), new BlockPoint(n * 2, 64, 0),
                new BlockPoint(n * 2 + 1, 64, 0), new NamespacedId("minecraft", "wheat"), 180,
                CitizenTransportOrders.Priority.NORMAL), id(worker), CitizenTransportOrders.Transfer.PICKUP);
    }

    @Test
    void scopedWritesRemainIndependentAndReceiptIsConsumedOnlyOnce() throws Exception {
        var tasks = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(1_000_000);
        try (var sealing = new CitizenTransportSealing(new ScopedWorkQuota.Limits(4, 2, 1, 1), memory,
                directory -> DirectorySync.Outcome.FORCED, tasks::add)) {
            var a = selection(1, 10, 11, 90);
            var b = selection(2, 10, 12, 91);
            var c = selection(3, 20, 21, 92);
            byte[] bytes = {1, 2, 3};
            var first = sealing.submit(root.resolve("a"), a, bytes).orElseThrow();
            bytes[0] = 8;
            assertTrue(sealing.submit(root.resolve("same"), a, bytes).isEmpty());
            assertTrue(sealing.submit(root.resolve("local"), selection(4, 10, 11, 93), bytes).isEmpty());
            var second = sealing.submit(root.resolve("b"), b, bytes).orElseThrow();
            assertTrue(sealing.submit(root.resolve("kingdom"), selection(5, 10, 13, 94), bytes).isEmpty());
            assertTrue(sealing.submit(root.resolve("worker"), selection(6, 20, 21, 90), bytes).isEmpty());
            var third = sealing.submit(root.resolve("c"), c, bytes).orElseThrow();
            assertEquals(CitizenTransportSealing.Status.WAITING, sealing.take(first, a));
            tasks.removeLast().run();
            assertEquals(CitizenTransportSealing.Status.SEALED, sealing.take(third, c));
            assertEquals(CitizenTransportSealing.Status.WAITING, sealing.poll(first));
            tasks.removeFirst().run();
            assertEquals(CitizenTransportSealing.Status.STALE, sealing.take(first, b));
            assertEquals(CitizenTransportSealing.Status.SEALED, sealing.take(first, a));
            assertEquals(CitizenTransportSealing.Status.STALE, sealing.take(first, a));
            assertArrayEquals(new byte[]{1, 2, 3}, CitizenTransportJournal.load(root.resolve("a"), a));
            tasks.removeFirst().run();
            assertEquals(CitizenTransportSealing.Status.SEALED, sealing.take(second, b));
            assertEquals(0, memory.reservedBytes());
        }
    }

    @Test
    void worldLocalIntentNamesSeparateOrdersAndDirections() {
        var chosen = selection(1, 10, 11, 90);
        var deposit = new CitizenTransportJournal.Selection(chosen.order(), chosen.worker(),
                CitizenTransportOrders.Transfer.DEPOSIT);
        assertEquals(root, CitizenTransportSealing.intentPath(root, chosen).getParent());
        assertNotEquals(CitizenTransportSealing.intentPath(root, chosen),
                CitizenTransportSealing.intentPath(root, deposit));
        assertNotEquals(CitizenTransportSealing.intentPath(root, chosen),
                CitizenTransportSealing.intentPath(root, selection(2, 10, 11, 90)));
        try (var sealing = new CitizenTransportSealing(new ScopedWorkQuota.Limits(1, 1, 1, 1),
                new MemoryBudget(40_000), directory -> DirectorySync.Outcome.FORCED, root)) {
            var attempt = sealing.submit(chosen, new byte[]{1}).orElseThrow();
            sealing.close();
            assertEquals(CitizenTransportSealing.Status.STALE, sealing.poll(attempt));
            assertTrue(java.nio.file.Files.exists(CitizenTransportSealing.intentPath(root, chosen)));
            assertTrue(sealing.submit(deposit, new byte[]{1}).isEmpty());
        }
    }

    @Test
    void failedWriteNeverGrantsReceiptAndMemoryRefusalDoesNotConsumeQuota() {
        var tasks = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(40_000);
        try (var sealing = new CitizenTransportSealing(new ScopedWorkQuota.Limits(1, 1, 1, 1), memory,
                directory -> DirectorySync.Outcome.UNSUPPORTED, tasks::add)) {
            var a = selection(1, 10, 11, 90);
            assertTrue(sealing.submit(root.resolve("large"), a, new byte[2000]).isEmpty());
            var attempt = sealing.submit(root.resolve("intent"), a, new byte[]{1}).orElseThrow();
            tasks.removeFirst().run();
            assertEquals(CitizenTransportSealing.Status.FAILED, sealing.take(attempt, a));
            assertEquals(CitizenTransportSealing.Status.STALE, sealing.take(attempt, a));
            assertEquals(0, memory.reservedBytes());
            var next = sealing.submit(root.resolve("intent"), a, new byte[]{2}).orElseThrow();
            tasks.removeFirst().run();
            assertEquals(CitizenTransportSealing.Status.FAILED, sealing.take(next, a));
        }
    }
}
