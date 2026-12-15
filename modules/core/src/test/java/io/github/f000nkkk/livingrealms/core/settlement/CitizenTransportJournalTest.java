package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenTransportJournalTest {
    @TempDir Path root;
    private static UUID id(int n) { return new UUID(0, n); }
    private static CitizenTransportJournal.Selection selection(int worker, CitizenTransportOrders.Transfer transfer) {
        return new CitizenTransportJournal.Selection(new CitizenTransportOrders.Order(id(1), id(2), id(3),
                new NamespacedId("minecraft", "overworld"), new BlockPoint(0, 64, 0), new BlockPoint(1, 64, 0),
                new NamespacedId("minecraft", "wheat"), 180, CitizenTransportOrders.Priority.NORMAL), id(worker), transfer);
    }

    @Test
    void sealedRecordIsBoundToSelectionAndCannotBeOverwritten() throws IOException {
        var path = root.resolve("intent");
        var chosen = selection(4, CitizenTransportOrders.Transfer.PICKUP);
        byte[] payload = {1, 2, 3};
        CitizenTransportJournal.seal(path, chosen, payload, directory -> {
            assertEquals(root, directory);
            return DirectorySync.Outcome.FORCED;
        });
        payload[0] = 9;
        assertArrayEquals(new byte[]{1, 2, 3}, CitizenTransportJournal.load(path, chosen));
        assertThrows(IOException.class, () -> CitizenTransportJournal.seal(path, chosen, payload,
                directory -> DirectorySync.Outcome.FORCED));
        assertArrayEquals(new byte[]{1, 2, 3}, CitizenTransportJournal.load(path, chosen));
        assertThrows(IOException.class, () -> CitizenTransportJournal.load(path,
                selection(5, CitizenTransportOrders.Transfer.PICKUP)));
        assertThrows(IOException.class, () -> CitizenTransportJournal.load(path,
                selection(4, CitizenTransportOrders.Transfer.DEPOSIT)));
    }

    @Test
    void publicationPairRejectsMissingForeignAndReplacedEvidence() throws IOException {
        var path = root.resolve("intent");
        var chosen = selection(4, CitizenTransportOrders.Transfer.PICKUP);
        DirectorySync sync = directory -> DirectorySync.Outcome.FORCED;
        byte[] evidence = {1, 2, 3};
        CitizenTransportJournal.seal(path, chosen, evidence, sync);
        assertThrows(IOException.class, () -> CitizenTransportJournal.loadForReview(path, chosen));
        Files.delete(path);
        CitizenTransportJournal.sealForPublication(path, chosen, evidence, sync);
        var receipt = CitizenTransportJournal.receiptPath(path);
        assertArrayEquals(evidence, CitizenTransportJournal.loadForReview(path, chosen));
        assertEquals(chosen, CitizenTransportJournal.inspectAdmission(path, chosen.order().id(), chosen.transfer()));
        assertThrows(IOException.class, () -> CitizenTransportJournal.loadForReview(path,
                selection(5, CitizenTransportOrders.Transfer.PICKUP)));
        assertThrows(IOException.class, () -> CitizenTransportJournal.sealForPublication(path, chosen, evidence, sync));
        Files.delete(path);
        CitizenTransportJournal.seal(path, chosen, new byte[]{3, 2, 1}, sync);
        assertThrows(IOException.class, () -> CitizenTransportJournal.loadForReview(path, chosen));
        Files.delete(receipt);
        CitizenTransportJournal.seal(receipt, chosen, new byte[]{1}, sync);
        assertThrows(IOException.class, () -> CitizenTransportJournal.loadForReview(path, chosen));
    }

    @Test
    void publicationRefusalRetainsBothRecordsAndNeverOverwritesReceipt() throws IOException {
        var path = root.resolve("intent");
        var chosen = selection(4, CitizenTransportOrders.Transfer.PICKUP);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        DirectorySync sync = directory -> calls.incrementAndGet() < 3
                ? DirectorySync.Outcome.FORCED : DirectorySync.Outcome.UNSUPPORTED;
        assertThrows(IOException.class, () -> CitizenTransportJournal.sealForPublication(
                path, chosen, new byte[]{1}, sync));
        assertEquals(3, calls.get());
        assertTrue(Files.exists(path));
        var receipt = CitizenTransportJournal.receiptPath(path);
        assertTrue(Files.exists(receipt));
        byte[] originalReceipt = Files.readAllBytes(receipt);
        Files.delete(path);
        assertThrows(IOException.class, () -> CitizenTransportJournal.sealForPublication(
                path, chosen, new byte[]{2}, directory -> DirectorySync.Outcome.FORCED));
        assertFalse(Files.exists(path));
        assertArrayEquals(originalReceipt, Files.readAllBytes(receipt));
        assertThrows(IOException.class, () -> CitizenTransportJournal.loadForReview(path, chosen));
    }

    @Test
    void admissionSurvivesInterruptedIntentAndIsNeverAuthorityByItself() throws IOException {
        var path = root.resolve("intent");
        var chosen = selection(4, CitizenTransportOrders.Transfer.PICKUP);
        DirectorySync sync = directory -> DirectorySync.Outcome.FORCED;
        var admission = CitizenTransportJournal.admissionPath(path);
        assertThrows(IOException.class, () -> CitizenTransportJournal.sealForPublication(
                path, chosen, new byte[]{1}, directory -> DirectorySync.Outcome.UNSUPPORTED));
        assertFalse(Files.exists(path));
        assertFalse(Files.exists(CitizenTransportJournal.receiptPath(path)));
        assertEquals(chosen, CitizenTransportJournal.inspectAdmission(path, chosen.order().id(), chosen.transfer()));
        assertThrows(IOException.class, () -> CitizenTransportJournal.inspectAdmission(path, id(99), chosen.transfer()));
        assertThrows(IOException.class, () -> CitizenTransportJournal.inspectAdmission(
                path, chosen.order().id(), CitizenTransportOrders.Transfer.DEPOSIT));
        assertThrows(IOException.class, () -> CitizenTransportJournal.loadForReview(path, chosen));
        assertThrows(IOException.class, () -> CitizenTransportJournal.sealForPublication(
                path, chosen, new byte[]{1}, sync));
        byte[] bytes = Files.readAllBytes(admission);
        bytes[bytes.length - 1] ^= 1;
        Files.write(admission, bytes);
        assertThrows(IOException.class, () -> CitizenTransportJournal.inspectAdmission(
                path, chosen.order().id(), chosen.transfer()));
        Files.delete(admission);
        CitizenTransportJournal.sealForPublication(path, chosen, new byte[]{1}, sync);
        Files.delete(admission);
        assertThrows(IOException.class, () -> CitizenTransportJournal.loadForReview(path, chosen));
    }

    @Test
    void admissionReaderRejectsInvalidMarkerAndOversizedRecord() throws IOException {
        var path = root.resolve("intent");
        var chosen = selection(4, CitizenTransportOrders.Transfer.PICKUP);
        var admission = CitizenTransportJournal.admissionPath(path);
        DirectorySync sync = directory -> DirectorySync.Outcome.FORCED;
        CitizenTransportJournal.seal(admission, chosen, new byte[]{2}, sync);
        assertThrows(IOException.class, () -> CitizenTransportJournal.inspectAdmission(
                path, chosen.order().id(), chosen.transfer()));
        Files.write(admission, new byte[8192]);
        assertThrows(IOException.class, () -> CitizenTransportJournal.inspectAdmission(
                path, chosen.order().id(), chosen.transfer()));
    }

    @Test
    void completionIsSelectionBoundAndRetriesOnlyExactDurabilityBarrier() throws IOException {
        var chosen = selection(4, CitizenTransportOrders.Transfer.DEPOSIT);
        var path = CitizenTransportSealing.intentPath(root, chosen);
        byte[] evidence = {1, 2, 3};
        String identity = CitizenTransportJournal.evidenceIdentity(evidence);
        DirectorySync sync = directory -> DirectorySync.Outcome.FORCED;
        CitizenTransportJournal.sealForPublication(path, chosen, evidence, sync);
        var target = CitizenTransportJournal.completionPath(path);
        assertThrows(IOException.class, () -> CitizenTransportJournal.sealCompletion(path, chosen, 5023,
                CitizenTransportJournal.evidenceIdentity(new byte[]{9}), sync));
        assertFalse(Files.exists(target));
        assertThrows(IOException.class, () -> CitizenTransportJournal.sealCompletion(path, chosen, 5023,
                identity, directory -> DirectorySync.Outcome.UNSUPPORTED));
        byte[] original = Files.readAllBytes(target);
        // Readable after a failed force is only a candidate, not confirmation of durability.
        var candidate = CitizenTransportJournal.inspectCompletion(path, chosen, 5023);
        assertEquals(identity, candidate.evidenceIdentity());
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        assertEquals(candidate, CitizenTransportJournal.sealCompletion(path, chosen, 5023, identity, directory -> {
            calls.incrementAndGet();
            return DirectorySync.Outcome.FORCED;
        }));
        assertEquals(1, calls.get());
        assertArrayEquals(original, Files.readAllBytes(target));
        assertThrows(IOException.class, () -> CitizenTransportJournal.sealCompletion(path, chosen, 5024, identity, sync));
        assertThrows(IOException.class, () -> CitizenTransportJournal.inspectCompletion(path,
                selection(5, CitizenTransportOrders.Transfer.DEPOSIT), 5023));
        assertArrayEquals(original, Files.readAllBytes(target));
        Files.delete(CitizenTransportJournal.receiptPath(path));
        assertThrows(IOException.class, () -> CitizenTransportJournal.inspectCompletion(path, chosen, 5023));
        assertThrows(IOException.class, () -> CitizenTransportJournal.sealCompletion(path, chosen, 5023, identity, sync));
    }

    @Test
    void completionRejectsPickupAndDamagedExistingRecordWithoutOverwrite() throws IOException {
        var pickup = selection(4, CitizenTransportOrders.Transfer.PICKUP);
        var deposit = selection(4, CitizenTransportOrders.Transfer.DEPOSIT);
        DirectorySync sync = directory -> DirectorySync.Outcome.FORCED;
        byte[] evidence = {1, 2};
        String identity = CitizenTransportJournal.evidenceIdentity(evidence);
        var first = CitizenTransportSealing.intentPath(root, pickup);
        var second = CitizenTransportSealing.intentPath(root, deposit);
        CitizenTransportJournal.sealForPublication(first, pickup, evidence, sync);
        CitizenTransportJournal.sealForPublication(second, deposit, evidence, sync);
        assertThrows(IOException.class, () -> CitizenTransportJournal.sealCompletion(first, pickup, 5023, identity, sync));
        assertFalse(Files.exists(CitizenTransportJournal.completionPath(first)));
        CitizenTransportJournal.sealCompletion(second, deposit, 5023, identity, sync);
        var target = CitizenTransportJournal.completionPath(second);
        byte[] damaged = Files.readAllBytes(target);
        damaged[damaged.length - 1] ^= 1;
        Files.write(target, damaged);
        assertThrows(IOException.class, () -> CitizenTransportJournal.sealCompletion(second, deposit, 5023, identity, sync));
        assertArrayEquals(damaged, Files.readAllBytes(target));
    }

    @Test
    void interruptedCleanupKeepsEveryRemainingAdmissionRecoverableAndIsRetryable() throws IOException {
        var pickup = selection(4, CitizenTransportOrders.Transfer.PICKUP);
        var deposit = selection(4, CitizenTransportOrders.Transfer.DEPOSIT);
        var first = CitizenTransportSealing.intentPath(root, pickup);
        var second = CitizenTransportSealing.intentPath(root, deposit);
        DirectorySync sync = directory -> DirectorySync.Outcome.FORCED;
        byte[] evidence = {1, 2, 3};
        CitizenTransportJournal.sealForPublication(first, pickup, evidence, sync);
        CitizenTransportJournal.sealForPublication(second, deposit, evidence, sync);
        CitizenTransportJournal.sealCompletion(second, deposit, 5023,
                CitizenTransportJournal.evidenceIdentity(evidence), sync);
        var row = new CitizenTransportOrders.SavedOrder(deposit.order(), deposit.worker(),
                CitizenTransportOrders.Phase.RELEASE_CONFIRMED);
        var domain = CitizenTransportOrders.restore(CitizenTransportOrders.DEFAULT_LIMITS, java.util.List.of(row))
                .orElseThrow();
        var ticket = domain.current(row.order().id()).orElseThrow();
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        assertThrows(IOException.class, () -> CitizenTransportJournal.cleanReleased(root, row,
                directory -> calls.incrementAndGet() == 3 ? DirectorySync.Outcome.UNSUPPORTED
                        : DirectorySync.Outcome.FORCED));
        assertEquals(java.util.List.of(row), CitizenTransportRecovery.reconcile(root, domain.limits(), java.util.List.of(row)));
        assertTrue(domain.ownsWorker(row.worker()));
        var receipt = CitizenTransportJournal.cleanReleased(root, row, sync);
        try (var files = Files.list(root)) {
            assertEquals(0, files.count());
        }
        assertEquals(java.util.List.of(row), CitizenTransportRecovery.reconcile(root, domain.limits(), java.util.List.of(row)));
        var foreign = CitizenTransportOrders.restore(domain.limits(), java.util.List.of(row)).orElseThrow();
        assertFalse(foreign.retireReleased(ticket, receipt));
        assertTrue(domain.retireReleased(ticket, receipt));
        assertFalse(domain.retireReleased(ticket, receipt));
        assertFalse(domain.ownsWorker(row.worker()));
        assertTrue(domain.snapshot().isEmpty());
        assertTrue(CitizenTransportRecovery.reconcile(root, domain.limits(), domain.snapshot()).isEmpty());
    }

    @Test
    void cleanupValidatesAllRemainingRecordsBeforeDeletingAny() throws IOException {
        var pickup = selection(4, CitizenTransportOrders.Transfer.PICKUP);
        var deposit = selection(4, CitizenTransportOrders.Transfer.DEPOSIT);
        var first = CitizenTransportSealing.intentPath(root, pickup);
        var second = CitizenTransportSealing.intentPath(root, deposit);
        DirectorySync sync = directory -> DirectorySync.Outcome.FORCED;
        CitizenTransportJournal.sealForPublication(first, pickup, new byte[]{1}, sync);
        CitizenTransportJournal.sealForPublication(second, deposit, new byte[]{2}, sync);
        var row = new CitizenTransportOrders.SavedOrder(deposit.order(), deposit.worker(),
                CitizenTransportOrders.Phase.RELEASE_CONFIRMED);
        var bad = CitizenTransportJournal.receiptPath(second);
        byte[] original = Files.readAllBytes(bad);
        original[original.length - 1] ^= 1;
        Files.write(bad, original);
        assertThrows(IOException.class, () -> CitizenTransportJournal.cleanReleased(root, row, sync));
        assertArrayEquals(new byte[]{1}, CitizenTransportJournal.loadForReview(first, pickup));
        assertTrue(Files.exists(second));
        assertArrayEquals(original, Files.readAllBytes(bad));
    }

    @Test
    void tornOrTamperedRecordFailsAndUnsupportedForceRetainsIntent() throws IOException {
        var path = root.resolve("intent");
        var chosen = selection(4, CitizenTransportOrders.Transfer.PICKUP);
        assertThrows(IOException.class, () -> CitizenTransportJournal.seal(path, chosen, new byte[0],
                directory -> DirectorySync.Outcome.FORCED));
        assertFalse(Files.exists(path));
        assertThrows(IOException.class, () -> CitizenTransportJournal.seal(path, chosen, new byte[]{1, 2, 3},
                directory -> DirectorySync.Outcome.UNSUPPORTED));
        assertTrue(Files.exists(path));
        assertArrayEquals(new byte[]{1, 2, 3}, CitizenTransportJournal.load(path, chosen));
        byte[] original = Files.readAllBytes(path);
        var damaged = original.clone();
        damaged[damaged.length - 33] ^= 1;
        Files.write(path, damaged);
        assertThrows(IOException.class, () -> CitizenTransportJournal.load(path, chosen));
        Files.write(path, java.util.Arrays.copyOf(original, original.length - 1));
        assertThrows(IOException.class, () -> CitizenTransportJournal.load(path, chosen));
        assertThrows(IOException.class, () -> CitizenTransportJournal.load(root.resolve("missing"), chosen));
    }
}
