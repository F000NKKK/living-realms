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
            assertTrue(java.nio.file.Files.exists(CitizenTransportJournal.receiptPath(
                    CitizenTransportSealing.intentPath(root, chosen))));
            assertTrue(java.nio.file.Files.exists(CitizenTransportJournal.admissionPath(
                    CitizenTransportSealing.intentPath(root, chosen))));
            assertTrue(sealing.submit(deposit, new byte[]{1}).isEmpty());
        }
    }

    @Test
    void reviewUsesSharedAdmissionAndConsumesOnlyMatchingEvidence() throws Exception {
        var tasks = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(64L * 1024 * 1024);
        var a = selection(1, 10, 11, 90);
        var b = selection(2, 20, 21, 91);
        var path = root.resolve("intent");
        CitizenTransportJournal.sealForPublication(path, a, new byte[]{1, 2, 3}, directory -> DirectorySync.Outcome.FORCED);
        try (var sealing = new CitizenTransportSealing(new ScopedWorkQuota.Limits(2, 2, 2, 1),
                memory, directory -> DirectorySync.Outcome.FORCED, tasks::add)) {
            var review = sealing.review(path, a).orElseThrow();
            assertTrue(sealing.review(path, a).isEmpty());
            assertTrue(sealing.submit(path, a, new byte[]{1}).isEmpty());
            assertTrue(sealing.review(root.resolve("missing"), b).isEmpty());
            assertEquals(CitizenTransportSealing.ReviewStatus.STALE, sealing.takeReview(review, b).status());
            assertEquals(CitizenTransportSealing.ReviewStatus.WAITING, sealing.takeReview(review, a).status());
            tasks.removeFirst().run();
            var result = sealing.takeReview(review, a);
            assertEquals(CitizenTransportSealing.ReviewStatus.LOADED, result.status());
            result.evidence()[0] = 9;
            assertArrayEquals(new byte[]{1, 2, 3}, result.evidence());
            assertEquals(CitizenTransportSealing.ReviewStatus.STALE, sealing.takeReview(review, a).status());
            assertEquals(0, memory.reservedBytes());
            var missing = sealing.review(root.resolve("missing"), b).orElseThrow();
            tasks.removeFirst().run();
            assertEquals(CitizenTransportSealing.ReviewStatus.FAILED, sealing.takeReview(missing, b).status());
            assertEquals(0, memory.reservedBytes());
        }
    }

    @Test
    void intentDurabilityBarrierFailureNeverGrantsPublication() {
        var tasks = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(40_000);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        try (var sealing = new CitizenTransportSealing(new ScopedWorkQuota.Limits(1, 1, 1, 1), memory,
                directory -> calls.incrementAndGet() == 1
                        ? DirectorySync.Outcome.FORCED : DirectorySync.Outcome.UNSUPPORTED, tasks::add)) {
            var a = selection(1, 10, 11, 90);
            var attempt = sealing.submit(root.resolve("intent"), a, new byte[]{1}).orElseThrow();
            tasks.removeFirst().run();
            assertEquals(CitizenTransportSealing.Status.FAILED, sealing.take(attempt, a));
            assertEquals(CitizenTransportSealing.Status.STALE, sealing.take(attempt, a));
            assertEquals(0, memory.reservedBytes());
        }
    }

    @Test
    void lostProjectionQuarantinesWithoutWaitingAndDrainsOnlyFinishedWork() {
        var tasks = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(1_000_000);
        var orders = new CitizenTransportOrders();
        var a = selection(1, 10, 11, 90);
        var b = selection(2, 20, 21, 91);
        assertTrue(orders.submit(a.order()));
        assertTrue(orders.submit(b.order()));
        var first = orders.assign(a.order().id(), a.worker(), 180, 180, 180).orElseThrow();
        var second = orders.assign(b.order().id(), b.worker(), 180, 180, 180).orElseThrow();
        var hold = orders.holdPublication(first, a.transfer()).orElseThrow();
        var other = orders.holdPublication(second, b.transfer()).orElseThrow();
        var alive = new java.util.concurrent.atomic.AtomicBoolean(true);
        try (var sealing = new CitizenTransportSealing(new ScopedWorkQuota.Limits(2, 1, 1, 1), memory,
                directory -> DirectorySync.Outcome.FORCED, tasks::add)) {
            var attempt = sealing.submit(root.resolve("a"), a, new byte[]{1}).orElseThrow();
            var independent = sealing.submit(root.resolve("b"), b, new byte[]{2}).orElseThrow();
            assertFalse(sealing.monitor(attempt, a, new CitizenTransportOrders(), hold, alive::get));
            assertTrue(sealing.monitor(attempt, a, orders, hold, alive::get));
            assertTrue(sealing.monitor(independent, b, orders, other, () -> true));
            sealing.maintain();
            assertTrue(orders.isPublicationCurrent(hold, a));
            long retained = memory.reservedBytes();
            alive.set(false);
            sealing.maintain();
            assertEquals(CitizenTransportOrders.Phase.UNCERTAIN, orders.current(a.order().id()).orElseThrow().phase());
            assertTrue(orders.ownsWorker(a.worker()));
            assertFalse(orders.isPublicationCurrent(hold, a));
            assertEquals(CitizenTransportSealing.Status.STALE, sealing.take(attempt, a));
            assertEquals(retained, memory.reservedBytes());
            tasks.removeLast().run();
            assertEquals(CitizenTransportSealing.Status.SEALED, sealing.take(independent, b));
            assertEquals(CitizenTransportOrders.NativeOutcome.APPLIED,
                    orders.execute(other, () -> CitizenTransportOrders.NativeOutcome.APPLIED).orElseThrow());
            assertTrue(memory.reservedBytes() > 0);
            tasks.removeFirst().run();
            sealing.maintain();
            assertEquals(0, memory.reservedBytes());
            assertEquals(CitizenTransportSealing.Status.STALE, sealing.take(attempt, a));
            assertTrue(orders.execute(hold, () -> fail("abandoned publication")).isEmpty());
            assertTrue(java.nio.file.Files.exists(root.resolve("a")));
        }
    }

    @Test
    void lostReviewProjectionDrainsReadWithoutReleasingCustodyAndAllowsFreshReview() throws Exception {
        var tasks = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(80_000_000);
        var orders = new CitizenTransportOrders();
        var a = selection(1, 10, 11, 90);
        var b = selection(2, 20, 21, 91);
        assertTrue(orders.submit(a.order()));
        assertTrue(orders.submit(b.order()));
        var first = orders.assign(a.order().id(), a.worker(), 180, 180, 180).orElseThrow();
        var second = orders.assign(b.order().id(), b.worker(), 180, 180, 180).orElseThrow();
        assertEquals(CitizenTransportOrders.NativeOutcome.UNCERTAIN,
                orders.execute(orders.holdPublication(first, a.transfer()).orElseThrow(),
                        () -> CitizenTransportOrders.NativeOutcome.UNCERTAIN).orElseThrow());
        var ticket = orders.current(a.order().id()).orElseThrow();
        var alive = new java.util.concurrent.atomic.AtomicBoolean(true);
        var path = root.resolve("a");
        CitizenTransportJournal.sealForPublication(path, a, new byte[]{1, 2},
                directory -> DirectorySync.Outcome.FORCED);
        try (var sealing = new CitizenTransportSealing(new ScopedWorkQuota.Limits(2, 1, 1, 1), memory,
                directory -> DirectorySync.Outcome.FORCED, tasks::add)) {
            var review = sealing.review(path, a).orElseThrow();
            assertFalse(sealing.monitorReview(review, a, new CitizenTransportOrders(), ticket, alive::get));
            assertTrue(sealing.monitorReview(review, a, orders, ticket, alive::get));
            var publication = orders.holdPublication(second, b.transfer()).orElseThrow();
            var independent = sealing.submit(root.resolve("b"), b, new byte[]{3}).orElseThrow();
            assertTrue(sealing.monitor(independent, b, orders, publication, () -> true));
            alive.set(false);
            sealing.maintain();
            long reserved = memory.reservedBytes();
            assertEquals(CitizenTransportSealing.ReviewStatus.STALE, sealing.takeReview(review, a).status());
            assertEquals(reserved, memory.reservedBytes());
            assertTrue(sealing.review(path, a).isEmpty());
            tasks.removeLast().run();
            assertEquals(CitizenTransportSealing.Status.SEALED, sealing.take(independent, b));
            assertEquals(CitizenTransportOrders.NativeOutcome.APPLIED,
                    orders.execute(publication, () -> CitizenTransportOrders.NativeOutcome.APPLIED).orElseThrow());
            tasks.removeFirst().run();
            sealing.maintain();
            assertEquals(0, memory.reservedBytes());
            assertSame(ticket, orders.current(a.order().id()).orElseThrow());
            assertTrue(orders.ownsWorker(a.worker()));
            assertTrue(java.nio.file.Files.exists(path));
            alive.set(true);
            var fresh = sealing.review(path, a).orElseThrow();
            assertTrue(sealing.monitorReview(fresh, a, orders, ticket, alive::get));
            tasks.removeFirst().run();
            assertEquals(CitizenTransportSealing.ReviewStatus.STALE, sealing.takeReview(review, a).status());
            assertEquals(CitizenTransportSealing.ReviewStatus.LOADED, sealing.takeReview(fresh, a).status());
            assertEquals(0, memory.reservedBytes());
        }
    }

    @Test
    void explicitReviewAbandonmentDiscardsCompletedEvidence() throws Exception {
        var tasks = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(40_000_000);
        var a = selection(1, 10, 11, 90);
        var path = root.resolve("a");
        CitizenTransportJournal.sealForPublication(path, a, new byte[]{1},
                directory -> DirectorySync.Outcome.FORCED);
        try (var sealing = new CitizenTransportSealing(new ScopedWorkQuota.Limits(1, 1, 1, 1), memory,
                directory -> DirectorySync.Outcome.FORCED, tasks::add)) {
            var review = sealing.review(path, a).orElseThrow();
            tasks.removeFirst().run();
            sealing.abandonReview(review);
            assertEquals(CitizenTransportSealing.ReviewStatus.STALE, sealing.takeReview(review, a).status());
            sealing.maintain();
            assertEquals(0, memory.reservedBytes());
            assertEquals(CitizenTransportSealing.ReviewStatus.STALE, sealing.takeReview(review, a).status());
        }
    }

    @Test
    void closeAbandonsMonitoredPublicationEvenAfterSealingCompletes() {
        var tasks = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(1_000_000);
        var orders = new CitizenTransportOrders();
        var a = selection(1, 10, 11, 90);
        assertTrue(orders.submit(a.order()));
        var ticket = orders.assign(a.order().id(), a.worker(), 180, 180, 180).orElseThrow();
        var hold = orders.holdPublication(ticket, a.transfer()).orElseThrow();
        try (var sealing = new CitizenTransportSealing(new ScopedWorkQuota.Limits(1, 1, 1, 1), memory,
                directory -> DirectorySync.Outcome.FORCED, tasks::add)) {
            var attempt = sealing.submit(root.resolve("a"), a, new byte[]{1}).orElseThrow();
            assertTrue(sealing.monitor(attempt, a, orders, hold, () -> true));
            tasks.removeFirst().run();
            sealing.close();
            assertEquals(CitizenTransportOrders.Phase.UNCERTAIN, orders.current(a.order().id()).orElseThrow().phase());
            assertEquals(0, memory.reservedBytes());
            assertEquals(CitizenTransportSealing.Status.STALE, sealing.take(attempt, a));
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

    @Test
    void receiptConsumptionQuarantinesLostProjectionBeforeTheNextMaintenanceTick() throws Exception {
        var tasks = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(1_000_000);
        var orders = new CitizenTransportOrders();
        var a = selection(1, 10, 11, 90);
        var b = selection(2, 20, 21, 91);
        assertTrue(orders.submit(a.order()));
        assertTrue(orders.submit(b.order()));
        var first = orders.assign(a.order().id(), a.worker(), 180, 180, 180).orElseThrow();
        var second = orders.assign(b.order().id(), b.worker(), 180, 180, 180).orElseThrow();
        var hold = orders.holdPublication(first, a.transfer()).orElseThrow();
        var other = orders.holdPublication(second, b.transfer()).orElseThrow();
        var alive = new java.util.concurrent.atomic.AtomicBoolean(true);
        var path = root.resolve("lost");
        try (var sealing = new CitizenTransportSealing(new ScopedWorkQuota.Limits(2, 1, 1, 1), memory,
                directory -> DirectorySync.Outcome.FORCED, tasks::add)) {
            var attempt = sealing.submit(path, a, new byte[]{1}).orElseThrow();
            var independent = sealing.submit(root.resolve("independent"), b, new byte[]{2}).orElseThrow();
            assertTrue(sealing.monitor(attempt, a, orders, hold, alive::get));
            assertTrue(sealing.monitor(independent, b, orders, other, () -> true));
            sealing.maintain();
            long reserved = memory.reservedBytes();
            alive.set(false);
            // Do not call maintain: consumption itself must detect the lost projection.
            assertEquals(CitizenTransportSealing.Status.STALE, sealing.take(attempt, a));
            assertEquals(CitizenTransportOrders.Phase.UNCERTAIN, orders.current(a.order().id()).orElseThrow().phase());
            assertTrue(orders.ownsWorker(a.worker()));
            assertEquals(reserved, memory.reservedBytes());
            assertTrue(sealing.submit(path, a, new byte[]{1}).isEmpty());
            assertTrue(orders.execute(hold, () -> fail("stale worker must not publish")).isEmpty());
            tasks.removeLast().run();
            assertEquals(CitizenTransportSealing.Status.SEALED, sealing.take(independent, b));
            assertEquals(CitizenTransportOrders.NativeOutcome.APPLIED,
                    orders.execute(other, () -> CitizenTransportOrders.NativeOutcome.APPLIED).orElseThrow());
            assertTrue(memory.reservedBytes() > 0);
            tasks.removeFirst().run();
            assertEquals(CitizenTransportSealing.Status.STALE, sealing.take(attempt, a));
            sealing.maintain();
            assertEquals(0, memory.reservedBytes());
            assertArrayEquals(new byte[]{1}, CitizenTransportJournal.loadForReview(path, a));
        }
    }

    @Test
    void completedWritesCannotBeConsumedAfterPublicationOrProjectionBecomesInvalid() throws Exception {
        for (String scenario : java.util.List.of("revoked", "broken", "revoked-during-probe")) {
            var tasks = new ArrayDeque<Runnable>();
            var memory = new MemoryBudget(40_000);
            var orders = new CitizenTransportOrders();
            var chosen = selection(1, 10, 11, 90);
            assertTrue(orders.submit(chosen.order()));
            var ticket = orders.assign(chosen.order().id(), chosen.worker(), 180, 180, 180).orElseThrow();
            var publication = orders.holdPublication(ticket, chosen.transfer()).orElseThrow();
            var broken = new java.util.concurrent.atomic.AtomicBoolean(false);
            var revokeDuringProbe = new java.util.concurrent.atomic.AtomicBoolean(false);
            var path = root.resolve("completed-" + scenario);
            try (var sealing = new CitizenTransportSealing(new ScopedWorkQuota.Limits(1, 1, 1, 1), memory,
                    directory -> DirectorySync.Outcome.FORCED, tasks::add)) {
                var attempt = sealing.submit(path, chosen, new byte[]{1}).orElseThrow();
                assertTrue(sealing.monitor(attempt, chosen, orders, publication, () -> {
                    if (broken.get()) throw new IllegalStateException("projection no longer readable");
                    if (revokeDuringProbe.get()) orders.abandonPublication(publication);
                    return true;
                }));
                sealing.maintain();
                tasks.removeFirst().run();
                assertEquals(CitizenTransportSealing.Status.SEALED, sealing.poll(attempt));
                switch (scenario) {
                    case "revoked" -> assertTrue(orders.abandonPublication(publication));
                    case "broken" -> broken.set(true);
                    case "revoked-during-probe" -> revokeDuringProbe.set(true);
                    default -> throw new AssertionError(scenario);
                }
                assertEquals(CitizenTransportSealing.Status.STALE, sealing.take(attempt, chosen));
                assertEquals(CitizenTransportOrders.Phase.UNCERTAIN,
                        orders.current(chosen.order().id()).orElseThrow().phase());
                assertTrue(orders.ownsWorker(chosen.worker()));
                assertTrue(memory.reservedBytes() > 0);
                assertTrue(orders.execute(publication, () -> fail("invalid receipt must not publish")).isEmpty());
                sealing.maintain();
                assertEquals(0, memory.reservedBytes());
                assertArrayEquals(new byte[]{1}, CitizenTransportJournal.loadForReview(path, chosen));
            }
        }
    }

    @Test
    void rejectedExecutorSubmissionReleasesWriteAndReviewReservationsForRetry() throws Exception {
        var tasks = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(40_000_000);
        var accepting = new java.util.concurrent.atomic.AtomicBoolean(false);
        var chosen = selection(1, 10, 11, 90);
        var path = root.resolve("retry");
        try (var sealing = new CitizenTransportSealing(new ScopedWorkQuota.Limits(1, 1, 1, 1), memory,
                directory -> DirectorySync.Outcome.FORCED, task -> {
                    if (!accepting.get()) throw new java.util.concurrent.RejectedExecutionException();
                    tasks.add(task);
                })) {
            assertThrows(java.util.concurrent.RejectedExecutionException.class,
                    () -> sealing.submit(path, chosen, new byte[]{1}));
            assertEquals(0, memory.reservedBytes());
            assertFalse(java.nio.file.Files.exists(path));
            accepting.set(true);
            var attempt = sealing.submit(path, chosen, new byte[]{1}).orElseThrow();
            tasks.removeFirst().run();
            assertEquals(CitizenTransportSealing.Status.SEALED, sealing.take(attempt, chosen));
            assertEquals(0, memory.reservedBytes());
            accepting.set(false);
            assertThrows(java.util.concurrent.RejectedExecutionException.class, () -> sealing.review(path, chosen));
            assertEquals(0, memory.reservedBytes());
            accepting.set(true);
            var review = sealing.review(path, chosen).orElseThrow();
            tasks.removeFirst().run();
            var result = sealing.takeReview(review, chosen);
            assertEquals(CitizenTransportSealing.ReviewStatus.LOADED, result.status());
            assertArrayEquals(new byte[]{1}, result.evidence());
            assertEquals(0, memory.reservedBytes());
        }
    }

    @Test
    void deniedReviewMemoryDoesNotOccupyWorkerOrOrderQuota() {
        var tasks = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(40_000);
        var chosen = selection(1, 10, 11, 90);
        var path = root.resolve("intent");
        try (var sealing = new CitizenTransportSealing(new ScopedWorkQuota.Limits(1, 1, 1, 1), memory,
                directory -> DirectorySync.Outcome.FORCED, tasks::add)) {
            assertTrue(sealing.review(chosen).isEmpty()); // no configured world root
            assertTrue(sealing.submit(chosen, new byte[]{1}).isEmpty());
            assertTrue(sealing.review(path, chosen).isEmpty());
            assertEquals(0, memory.reservedBytes());
            assertTrue(tasks.isEmpty());
            var attempt = sealing.submit(path, chosen, new byte[]{1}).orElseThrow();
            tasks.removeFirst().run();
            assertEquals(CitizenTransportSealing.Status.SEALED, sealing.take(attempt, chosen));
            assertEquals(0, memory.reservedBytes());
            sealing.close();
            assertTrue(sealing.review(path, chosen).isEmpty());
        }
    }

    @Test
    void reviewRejectsTicketReplacedDuringProjectionProbeAtConsumption() throws Exception {
        var tasks = new ArrayDeque<Runnable>();
        var memory = new MemoryBudget(40_000_000);
        var orders = new CitizenTransportOrders();
        var chosen = selection(1, 10, 11, 90);
        assertTrue(orders.submit(chosen.order()));
        var assigned = orders.assign(chosen.order().id(), chosen.worker(), 180, 180, 180).orElseThrow();
        assertEquals(CitizenTransportOrders.NativeOutcome.UNCERTAIN,
                orders.execute(orders.holdPublication(assigned, chosen.transfer()).orElseThrow(),
                        () -> CitizenTransportOrders.NativeOutcome.UNCERTAIN).orElseThrow());
        var ticket = orders.current(chosen.order().id()).orElseThrow();
        var path = root.resolve("review-replaced");
        CitizenTransportJournal.sealForPublication(path, chosen, new byte[]{1},
                directory -> DirectorySync.Outcome.FORCED);
        var replaceDuringProbe = new java.util.concurrent.atomic.AtomicBoolean(false);
        try (var sealing = new CitizenTransportSealing(new ScopedWorkQuota.Limits(1, 1, 1, 1), memory,
                directory -> DirectorySync.Outcome.FORCED, tasks::add)) {
            var review = sealing.review(path, chosen).orElseThrow();
            assertTrue(sealing.monitorReview(review, chosen, orders, ticket, () -> {
                if (replaceDuringProbe.get()) {
                    orders.recoverConfirmedPickup(ticket, chosen).orElseThrow();
                }
                return true;
            }));
            sealing.maintain();
            tasks.removeFirst().run();
            long reserved = memory.reservedBytes();
            replaceDuringProbe.set(true);
            var rejected = sealing.takeReview(review, chosen);
            assertEquals(CitizenTransportSealing.ReviewStatus.STALE, rejected.status());
            assertArrayEquals(new byte[0], rejected.evidence());
            assertEquals(CitizenTransportOrders.Phase.CARRYING,
                    orders.current(chosen.order().id()).orElseThrow().phase());
            assertTrue(orders.ownsWorker(chosen.worker()));
            assertEquals(reserved, memory.reservedBytes());
            sealing.maintain();
            assertEquals(0, memory.reservedBytes());
            assertEquals(CitizenTransportSealing.ReviewStatus.STALE, sealing.takeReview(review, chosen).status());
            assertArrayEquals(new byte[]{1}, CitizenTransportJournal.loadForReview(path, chosen));
        }
    }

    @Test
    void withdrawalDuringReviewProbeIsStickyForMaintenanceAndConsumption() throws Exception {
        for (boolean duringMaintenance : new boolean[]{true, false}) {
            var tasks = new ArrayDeque<Runnable>();
            var memory = new MemoryBudget(40_000_000);
            var orders = new CitizenTransportOrders();
            var chosen = selection(1, 10, 11, 90);
            assertTrue(orders.submit(chosen.order()));
            var assigned = orders.assign(chosen.order().id(), chosen.worker(), 180, 180, 180).orElseThrow();
            assertEquals(CitizenTransportOrders.NativeOutcome.UNCERTAIN,
                    orders.execute(orders.holdPublication(assigned, chosen.transfer()).orElseThrow(),
                            () -> CitizenTransportOrders.NativeOutcome.UNCERTAIN).orElseThrow());
            var ticket = orders.current(chosen.order().id()).orElseThrow();
            var path = root.resolve("review-withdrawal-" + duringMaintenance);
            CitizenTransportJournal.sealForPublication(path, chosen, new byte[]{2},
                    directory -> DirectorySync.Outcome.FORCED);
            try (var sealing = new CitizenTransportSealing(new ScopedWorkQuota.Limits(1, 1, 1, 1), memory,
                    directory -> DirectorySync.Outcome.FORCED, tasks::add)) {
                var review = sealing.review(path, chosen).orElseThrow();
                assertTrue(sealing.monitorReview(review, chosen, orders, ticket, () -> {
                    sealing.abandonReview(review);
                    return true;
                }));
                try {
                    long reserved = memory.reservedBytes();
                    if (duringMaintenance) {
                        sealing.maintain();
                    }
                    var result = sealing.takeReview(review, chosen);
                    assertEquals(CitizenTransportSealing.ReviewStatus.STALE, result.status());
                    assertArrayEquals(new byte[0], result.evidence());
                    assertEquals(reserved, memory.reservedBytes());
                    assertTrue(sealing.review(path, chosen).isEmpty());
                } finally {
                    tasks.removeFirst().run();
                }
                sealing.maintain();
                assertEquals(0, memory.reservedBytes());
                assertSame(ticket, orders.current(chosen.order().id()).orElseThrow());
                assertTrue(orders.ownsWorker(chosen.worker()));
                var fresh = sealing.review(path, chosen).orElseThrow();
                assertTrue(sealing.monitorReview(fresh, chosen, orders, ticket, () -> true));
                tasks.removeFirst().run();
                var result = sealing.takeReview(fresh, chosen);
                assertEquals(CitizenTransportSealing.ReviewStatus.LOADED, result.status());
                assertArrayEquals(new byte[]{2}, result.evidence());
                assertEquals(0, memory.reservedBytes());
            }
        }
    }

    @Test
    void reviewRejectsThrowingProbeAndSkipsProbeForAlreadyReplacedTicket() throws Exception {
        for (boolean replacedBeforeProbe : new boolean[]{true, false}) {
            var tasks = new ArrayDeque<Runnable>();
            var memory = new MemoryBudget(40_000_000);
            var orders = new CitizenTransportOrders();
            var chosen = selection(1, 10, 11, 90);
            assertTrue(orders.submit(chosen.order()));
            var assigned = orders.assign(chosen.order().id(), chosen.worker(), 180, 180, 180).orElseThrow();
            assertEquals(CitizenTransportOrders.NativeOutcome.UNCERTAIN,
                    orders.execute(orders.holdPublication(assigned, chosen.transfer()).orElseThrow(),
                            () -> CitizenTransportOrders.NativeOutcome.UNCERTAIN).orElseThrow());
            var ticket = orders.current(chosen.order().id()).orElseThrow();
            var path = root.resolve("review-failure-" + replacedBeforeProbe);
            CitizenTransportJournal.sealForPublication(path, chosen, new byte[]{3},
                    directory -> DirectorySync.Outcome.FORCED);
            var probes = new java.util.concurrent.atomic.AtomicInteger();
            try (var sealing = new CitizenTransportSealing(new ScopedWorkQuota.Limits(1, 1, 1, 1), memory,
                    directory -> DirectorySync.Outcome.FORCED, tasks::add)) {
                var review = sealing.review(path, chosen).orElseThrow();
                tasks.removeFirst().run();
                assertFalse(sealing.monitorReview(review, chosen, orders, assigned, () -> true));
                assertTrue(sealing.monitorReview(review, chosen, orders, ticket, () -> {
                    probes.incrementAndGet();
                    throw new IllegalStateException("projection no longer readable");
                }));
                assertFalse(sealing.monitorReview(review, chosen, orders, ticket, () -> true));
                if (replacedBeforeProbe) {
                    orders.recoverConfirmedPickup(ticket, chosen).orElseThrow();
                }
                var result = sealing.takeReview(review, chosen);
                assertEquals(CitizenTransportSealing.ReviewStatus.STALE, result.status());
                assertArrayEquals(new byte[0], result.evidence());
                assertEquals(replacedBeforeProbe ? 0 : 1, probes.get());
                assertTrue(memory.reservedBytes() > 0);
                assertTrue(orders.ownsWorker(chosen.worker()));
                sealing.maintain();
                assertEquals(0, memory.reservedBytes());
                assertArrayEquals(new byte[]{3}, CitizenTransportJournal.loadForReview(path, chosen));
            }
        }
    }
}
