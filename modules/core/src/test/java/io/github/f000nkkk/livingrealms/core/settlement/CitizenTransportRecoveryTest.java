package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Phase.*;
import static io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.*;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenTransportRecoveryTest {
    @TempDir Path root;
    private static final ScopedWorkQuota.Limits LIMITS = new ScopedWorkQuota.Limits(4, 4, 4, 1);
    private static UUID id(int n) { return new UUID(0, n); }
    private static CitizenTransportOrders.Order order(int n) {
        return new CitizenTransportOrders.Order(id(n), id(10), id(11),
                new NamespacedId("minecraft", "overworld"), new BlockPoint(n * 2, 64, 0),
                new BlockPoint(n * 2 + 1, 64, 0), new NamespacedId("minecraft", "wheat"), 180,
                CitizenTransportOrders.Priority.NORMAL);
    }
    private static CitizenTransportOrders.SavedOrder queued(CitizenTransportOrders.Order order) {
        return new CitizenTransportOrders.SavedOrder(order, null, QUEUED);
    }
    private CitizenTransportJournal.Selection write(CitizenTransportOrders.Order order, int worker,
            CitizenTransportOrders.Transfer direction) throws IOException {
        var selection = new CitizenTransportJournal.Selection(order, id(worker), direction);
        var path = CitizenTransportSealing.intentPath(root, selection);
        CitizenTransportJournal.sealForPublication(path, selection, new byte[]{1, 2},
                directory -> DirectorySync.Outcome.FORCED);
        return selection;
    }

    @Test
    void staleQueuedCheckpointCannotDispatchBeforeCustodyReconciliation() throws IOException {
        var a = order(1);
        var b = order(2);
        var selected = write(a, 90, PICKUP);
        var initial = List.of(queued(b), queued(a));
        var result = CitizenTransportRecovery.reconcile(root, LIMITS, initial);
        assertEquals(queued(b), result.getFirst());
        assertEquals(new CitizenTransportOrders.SavedOrder(a, id(90), UNCERTAIN, Optional.of(PICKUP)),
                result.getLast());
        assertEquals(initial, List.of(queued(b), queued(a)));
        var restored = CitizenTransportOrders.restore(LIMITS, result).orElseThrow();
        var ticket = restored.current(a.id()).orElseThrow();
        assertEquals(selected, restored.recoverySelection(ticket).orElseThrow());
        assertTrue(restored.ownsWorker(id(90)));
        assertTrue(restored.assign(b.id(), id(90), 180, 180, 180).isEmpty());
        assertTrue(restored.holdPublication(ticket, PICKUP).isEmpty());
        assertArrayEquals(new byte[]{1, 2}, CitizenTransportJournal.loadForReview(
                CitizenTransportSealing.intentPath(root, selected), selected));
    }

    @Test
    void retainedPickupAndDepositDoNotInventCurrentDirection() throws IOException {
        var a = order(1);
        write(a, 90, PICKUP);
        var carrying = new CitizenTransportOrders.SavedOrder(a, id(90), CARRYING);
        var result = CitizenTransportRecovery.reconcile(root, LIMITS, List.of(carrying));
        assertEquals(UNCERTAIN, result.getFirst().phase());
        assertTrue(result.getFirst().uncertainTransfer().isEmpty());
        write(a, 90, DEPOSIT);
        result = CitizenTransportRecovery.reconcile(root, LIMITS, List.of(carrying));
        assertTrue(result.getFirst().uncertainTransfer().isEmpty());
        assertEquals(id(90), result.getFirst().worker());
    }

    @Test
    void missingCheckpointIsReconstructedButConflictingWorkersFailWithoutDeletingRecords() throws IOException {
        var a = order(1);
        var selected = write(a, 90, PICKUP);
        var missing = CitizenTransportRecovery.reconcile(root, LIMITS, List.of());
        assertEquals(List.of(new CitizenTransportOrders.SavedOrder(a, id(90), UNCERTAIN, Optional.of(PICKUP))),
                missing);
        var restored = CitizenTransportOrders.restore(LIMITS, missing).orElseThrow();
        assertTrue(restored.pending().isEmpty());
        assertTrue(restored.ownsWorker(id(90)));
        assertTrue(restored.holdPublication(restored.current(a.id()).orElseThrow(), PICKUP).isEmpty());
        var path = CitizenTransportSealing.intentPath(root, selected);
        assertTrue(Files.exists(path));
        assertThrows(IOException.class, () -> CitizenTransportRecovery.reconcile(root, LIMITS, List.of(
                new CitizenTransportOrders.SavedOrder(a, id(91), TO_SOURCE))));
        write(a, 91, DEPOSIT);
        assertThrows(IOException.class, () -> CitizenTransportRecovery.reconcile(root, LIMITS, List.of(queued(a))));
        assertTrue(Files.exists(CitizenTransportJournal.admissionPath(path)));
    }

    @Test
    void multipleMissingOrdersAreStableAndCannotExceedTheWorldQuota() throws IOException {
        var a = order(1);
        var b = order(2);
        var c = order(3);
        write(b, 91, PICKUP);
        write(a, 90, PICKUP);
        write(a, 90, DEPOSIT);
        var rows = CitizenTransportRecovery.reconcile(root, LIMITS, List.of(queued(c)));
        assertEquals(List.of(c, a, b), rows.stream().map(CitizenTransportOrders.SavedOrder::order).toList());
        assertEquals(UNCERTAIN, rows.get(1).phase());
        assertTrue(rows.get(1).uncertainTransfer().isEmpty());
        assertThrows(IOException.class, () -> CitizenTransportRecovery.reconcile(root,
                new ScopedWorkQuota.Limits(2, 2, 2, 1), List.of(queued(c))));
        var conflicting = new CitizenTransportOrders.Order(b.id(), b.kingdom(), b.settlement(),
                b.dimension(), b.source(), b.destination(), b.resource(), b.units() + 1, b.priority());
        write(conflicting, 91, DEPOSIT);
        assertThrows(IOException.class, () -> CitizenTransportRecovery.reconcile(root, LIMITS, List.of()));
    }

    @Test
    void interruptedAdmissionQuarantinesButIntentWithoutAdmissionRefuses() throws IOException {
        var a = order(1);
        var selected = new CitizenTransportJournal.Selection(a, id(90), PICKUP);
        var path = CitizenTransportSealing.intentPath(root, selected);
        assertThrows(IOException.class, () -> CitizenTransportJournal.sealForPublication(path, selected,
                new byte[]{1}, directory -> DirectorySync.Outcome.UNSUPPORTED));
        assertEquals(UNCERTAIN, CitizenTransportRecovery.reconcile(root, LIMITS,
                List.of(queued(a))).getFirst().phase());
        Files.delete(CitizenTransportJournal.admissionPath(path));
        CitizenTransportJournal.seal(path, selected, new byte[]{1}, directory -> DirectorySync.Outcome.FORCED);
        assertThrows(IOException.class, () -> CitizenTransportRecovery.reconcile(root, LIMITS, List.of(queued(a))));
    }

    @Test
    void untouchedCheckpointRemainsOrderedAndInvalidMetadataRefuses() throws IOException {
        var a = queued(order(1));
        var b = queued(order(2));
        Files.writeString(root.resolve("unrelated.dat"), "unchanged");
        assertEquals(List.of(b, a), CitizenTransportRecovery.reconcile(root, LIMITS, List.of(b, a)));
        assertThrows(IOException.class, () -> CitizenTransportRecovery.reconcile(root, LIMITS, List.of(a, a)));
        assertThrows(IOException.class, () -> CitizenTransportRecovery.reconcile(root,
                new ScopedWorkQuota.Limits(1, 1, 1, 1), List.of(a, b)));
        Files.writeString(root.resolve(CitizenTransportSealing.INTENT_PREFIX + "invalid"), "invalid");
        assertThrows(IOException.class, () -> CitizenTransportRecovery.reconcile(root, LIMITS, List.of(a)));
    }

    @Test
    void directionOnlyConflictIsLocalAndUnknownRemainsUnknownAcrossRestart() throws IOException {
        var a = order(1);
        var b = order(2);
        var independent = new CitizenTransportOrders.Order(b.id(), id(12), id(13), b.dimension(),
                b.source(), b.destination(), b.resource(), b.units(), b.priority());
        write(a, 90, DEPOSIT);
        var carrying = new CitizenTransportOrders.SavedOrder(a, id(90), CARRYING);
        var recovered = CitizenTransportRecovery.reconcile(root, LIMITS, List.of(carrying)).getFirst();
        assertEquals(Optional.of(DEPOSIT), recovered.uncertainTransfer());
        var conflicting = new CitizenTransportOrders.SavedOrder(a, id(90), UNCERTAIN, Optional.of(PICKUP));
        var result = CitizenTransportRecovery.reconcile(root, LIMITS, List.of(conflicting, queued(independent)));
        assertEquals(new CitizenTransportOrders.SavedOrder(a, id(90), UNCERTAIN), result.getFirst());
        assertEquals(queued(independent), result.getLast());
        var restored = CitizenTransportOrders.restore(LIMITS, result).orElseThrow();
        var ticket = restored.current(a.id()).orElseThrow();
        assertTrue(restored.ownsWorker(id(90)));
        assertTrue(restored.recoverySelection(ticket).isEmpty());
        assertTrue(restored.holdPublication(ticket, PICKUP).isEmpty());
        assertTrue(restored.holdPublication(ticket, DEPOSIT).isEmpty());
        assertTrue(restored.assign(independent.id(), id(90), 180, 180, 180).isEmpty());
        var overlap = new CitizenTransportOrders.Order(id(3), id(12), id(13), a.dimension(),
                a.source(), independent.destination(), a.resource(), a.units(), a.priority());
        assertTrue(restored.submit(overlap));
        assertTrue(restored.assign(overlap.id(), id(92), 180, 180, 180).isEmpty());
        var other = restored.assign(independent.id(), id(91), 180, 180, 180).orElseThrow();
        assertEquals(CitizenTransportOrders.NativeOutcome.APPLIED,
                restored.execute(other, PICKUP, () -> CitizenTransportOrders.NativeOutcome.APPLIED).orElseThrow());
        var again = CitizenTransportRecovery.reconcile(root, LIMITS, restored.snapshot());
        assertTrue(again.getFirst().uncertainTransfer().isEmpty());
        assertEquals(id(90), again.getFirst().worker());
    }

    @Test
    void releasedCheckpointRemainsInertDuringColdReconciliation() throws IOException {
        var a = order(1);
        write(a, 90, PICKUP);
        write(a, 90, DEPOSIT);
        var released = new CitizenTransportOrders.SavedOrder(a, id(90),
                CitizenTransportOrders.Phase.RELEASE_CONFIRMED);
        var rows = CitizenTransportRecovery.reconcile(root, LIMITS, List.of(released));
        assertEquals(List.of(released), rows);
        var restored = CitizenTransportOrders.restore(LIMITS, rows).orElseThrow();
        var ticket = restored.current(a.id()).orElseThrow();
        assertEquals(CitizenTransportOrders.Phase.RELEASE_CONFIRMED, ticket.phase());
        assertTrue(restored.ownsWorker(id(90)));
        assertTrue(restored.holdPublication(ticket, DEPOSIT).isEmpty());
        assertTrue(restored.recoverySelection(ticket).isEmpty());
    }

    @Test
    void confirmedDepositCheckpointSelectsReobservationButNeverRetiresOrReplays() throws IOException {
        var a = order(1);
        write(a, 90, PICKUP);
        var deposit = write(a, 90, DEPOSIT);
        var confirmed = new CitizenTransportOrders.SavedOrder(a, id(90),
                CitizenTransportOrders.Phase.DELIVERY_CONFIRMED);
        var first = CitizenTransportRecovery.reconcile(root, LIMITS, List.of(confirmed));
        assertEquals(UNCERTAIN, first.getFirst().phase());
        assertEquals(Optional.of(DEPOSIT), first.getFirst().uncertainTransfer());
        assertEquals(first, CitizenTransportRecovery.reconcile(root, LIMITS, first));
        var restored = CitizenTransportOrders.restore(LIMITS, first).orElseThrow();
        var ticket = restored.current(a.id()).orElseThrow();
        assertEquals(deposit, restored.recoverySelection(ticket).orElseThrow());
        assertTrue(restored.ownsWorker(id(90)));
        assertTrue(restored.holdPublication(ticket, DEPOSIT).isEmpty());
        var path = CitizenTransportSealing.intentPath(root, deposit);
        Files.delete(CitizenTransportJournal.receiptPath(path));
        Files.delete(path);
        Files.delete(CitizenTransportJournal.admissionPath(path));
        var missing = CitizenTransportRecovery.reconcile(root, LIMITS, List.of(confirmed));
        assertTrue(missing.getFirst().uncertainTransfer().isEmpty());
        assertEquals(UNCERTAIN, missing.getFirst().phase());
    }

    @Test
    void disappearingDirectionRecordDoesNotResolvePriorAmbiguity() throws IOException {
        var a = order(1);
        var pickup = write(a, 90, PICKUP);
        write(a, 90, DEPOSIT);
        var first = CitizenTransportRecovery.reconcile(root, LIMITS, List.of(queued(a)));
        var path = CitizenTransportSealing.intentPath(root, pickup);
        Files.delete(CitizenTransportJournal.receiptPath(path));
        Files.delete(path);
        Files.delete(CitizenTransportJournal.admissionPath(path));
        var next = CitizenTransportRecovery.reconcile(root, LIMITS, first);
        assertEquals(first, next);
    }

    @Test
    void independentlyKnownDirectionSurvivesOnlyMatchingSingleAdmission() throws IOException {
        var a = order(1);
        write(a, 90, PICKUP);
        var known = new CitizenTransportOrders.SavedOrder(a, id(90), UNCERTAIN, Optional.of(PICKUP));
        assertEquals(List.of(known), CitizenTransportRecovery.reconcile(root, LIMITS, List.of(known)));
        var returning = new CitizenTransportOrders.SavedOrder(a, id(90), RECOVERY);
        var result = CitizenTransportRecovery.reconcile(root, LIMITS, List.of(returning));
        assertEquals(List.of(new CitizenTransportOrders.SavedOrder(a, id(90), UNCERTAIN)), result);
        var restored = CitizenTransportOrders.restoreReconciled(LIMITS, result).orElseThrow();
        var ticket = restored.current(a.id()).orElseThrow();
        assertTrue(restored.recoverySelection(ticket).isEmpty());
        assertFalse(restored.unstartedRecoveryReady(ticket));
        assertTrue(restored.ownsWorker(id(90)));
        assertTrue(restored.holdPublication(ticket, PICKUP).isEmpty());
        assertTrue(restored.holdPublication(ticket, DEPOSIT).isEmpty());
    }

    @Test
    void conflictingOrderMetadataAndMalformedRecordNamesCannotReconstructCustody() throws IOException {
        var a = order(1);
        var selected = write(a, 90, PICKUP);
        var intent = CitizenTransportSealing.intentPath(root, selected);
        var original = Files.readAllBytes(intent);
        var changed = new CitizenTransportOrders.Order(a.id(), a.kingdom(), a.settlement(), a.dimension(),
                a.source(), a.destination(), a.resource(), a.units() + 1, a.priority());
        assertThrows(IOException.class, () -> CitizenTransportRecovery.reconcile(root, LIMITS, List.of(queued(changed))));
        var illegal = CitizenTransportJournal.completionPath(intent);
        Files.write(illegal, new byte[]{1});
        assertThrows(IOException.class, () -> CitizenTransportRecovery.reconcile(root, LIMITS, List.of(queued(a))));
        assertTrue(Files.exists(illegal));
        Files.delete(illegal);
        for (String malformed : List.of("0000000-00000-0000-0000-000000000001", "-".repeat(36))) {
            var invalid = root.resolve(CitizenTransportSealing.INTENT_PREFIX + malformed + "-PICKUP"
                    + CitizenTransportSealing.INTENT_SUFFIX);
            Files.write(invalid, new byte[]{1});
            assertThrows(IOException.class, () -> CitizenTransportRecovery.reconcile(root, LIMITS, List.of(queued(a))));
            assertTrue(Files.exists(invalid));
            Files.delete(invalid);
        }
        assertArrayEquals(original, Files.readAllBytes(intent));
        assertEquals(List.of(new CitizenTransportOrders.SavedOrder(a, id(90), UNCERTAIN, Optional.of(PICKUP))),
                CitizenTransportRecovery.reconcile(root, LIMITS, List.of(queued(a))));
    }


    @Test
    void knownCheckpointDirectionSurvivesBothAdmissionsAndCannotReplayAcrossRestarts() throws IOException {
        var a = order(1);
        var pickup = write(a, 90, PICKUP);
        var deposit = write(a, 90, DEPOSIT);
        for (var chosen : List.of(pickup, deposit)) {
            var known = new CitizenTransportOrders.SavedOrder(a, id(90), UNCERTAIN,
                    Optional.of(chosen.transfer()));
            var first = CitizenTransportRecovery.reconcile(root, LIMITS, List.of(known));
            assertEquals(List.of(known), first);
            var restored = CitizenTransportOrders.restoreReconciled(LIMITS, first).orElseThrow();
            var ticket = restored.current(a.id()).orElseThrow();
            assertEquals(chosen, restored.recoverySelection(ticket).orElseThrow());
            assertFalse(restored.unstartedRecoveryReady(ticket));
            assertTrue(restored.ownsWorker(id(90)));
            assertTrue(restored.holdPublication(ticket, PICKUP).isEmpty());
            assertTrue(restored.holdPublication(ticket, DEPOSIT).isEmpty());
            assertEquals(first, CitizenTransportRecovery.reconcile(root, LIMITS, restored.snapshot()));
        }
    }

    @Test
    void partialPublicationAtEveryBarrierNeverBecomesExecutableAfterColdRestore() throws IOException {
        for (var direction : List.of(PICKUP, DEPOSIT)) {
            for (int barrier = 1; barrier <= 3; barrier++) {
                var directory = Files.createDirectory(root.resolve(direction.name() + "-" + barrier));
                var a = order(1);
                var b = new CitizenTransportOrders.Order(id(2), id(12), id(13), a.dimension(),
                        new BlockPoint(20, 64, 0), new BlockPoint(21, 64, 0), a.resource(), a.units(), a.priority());
                var selected = new CitizenTransportJournal.Selection(a, id(90), direction);
                var path = CitizenTransportSealing.intentPath(directory, selected);
                var calls = new java.util.concurrent.atomic.AtomicInteger();
                int failedBarrier = barrier;
                assertThrows(IOException.class, () -> CitizenTransportJournal.sealForPublication(
                        path, selected, new byte[]{1, 2},
                        ignored -> calls.incrementAndGet() == failedBarrier
                                ? DirectorySync.Outcome.UNSUPPORTED : DirectorySync.Outcome.FORCED));
                assertEquals(barrier, calls.get());
                var checkpoint = new CitizenTransportOrders.SavedOrder(a, id(90), UNCERTAIN,
                        Optional.of(direction));
                var rows = CitizenTransportRecovery.reconcile(directory, LIMITS, List.of(checkpoint, queued(b)));
                assertEquals(List.of(checkpoint, queued(b)), rows);
                var restored = CitizenTransportOrders.restoreReconciled(LIMITS, rows).orElseThrow();
                var ticket = restored.current(a.id()).orElseThrow();
                assertEquals(selected, restored.recoverySelection(ticket).orElseThrow());
                assertTrue(restored.ownsWorker(id(90)));
                assertFalse(restored.unstartedRecoveryReady(ticket));
                assertTrue(restored.holdPublication(ticket, PICKUP).isEmpty());
                assertTrue(restored.holdPublication(ticket, DEPOSIT).isEmpty());
                assertTrue(restored.assign(b.id(), id(90), 180, 180, 180).isEmpty());
                assertTrue(restored.assign(b.id(), id(91), 180, 180, 180).isPresent());
                try (var files = Files.list(directory)) {
                    assertEquals(barrier, files.count());
                }
            }
        }
    }
}
