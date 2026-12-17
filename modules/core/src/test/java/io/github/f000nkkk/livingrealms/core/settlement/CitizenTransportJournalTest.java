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

    @Test
    void cleanupRetriesEveryDurabilityBarrierWithoutRetiringAnUnconfirmedOrder() throws IOException {
        var pickup = selection(4, CitizenTransportOrders.Transfer.PICKUP);
        var deposit = selection(4, CitizenTransportOrders.Transfer.DEPOSIT);
        DirectorySync sync = directory -> DirectorySync.Outcome.FORCED;
        byte[] evidence = {4, 8, 15, 16};
        var row = new CitizenTransportOrders.SavedOrder(deposit.order(), deposit.worker(),
                CitizenTransportOrders.Phase.RELEASE_CONFIRMED);
        // Initial directory barrier, followed by one barrier per seven retained records.
        for (int barrier = 1; barrier <= 8; barrier++) {
            var directory = Files.createDirectory(root.resolve("barrier-" + barrier));
            var first = CitizenTransportSealing.intentPath(directory, pickup);
            var second = CitizenTransportSealing.intentPath(directory, deposit);
            CitizenTransportJournal.sealForPublication(first, pickup, evidence, sync);
            CitizenTransportJournal.sealForPublication(second, deposit, evidence, sync);
            CitizenTransportJournal.sealCompletion(second, deposit, 5023,
                    CitizenTransportJournal.evidenceIdentity(evidence), sync);
            var domain = CitizenTransportOrders.restore(CitizenTransportOrders.DEFAULT_LIMITS, java.util.List.of(row))
                    .orElseThrow();
            var ticket = domain.current(row.order().id()).orElseThrow();
            var calls = new java.util.concurrent.atomic.AtomicInteger();
            int interruptedAt = barrier;
            assertThrows(IOException.class, () -> CitizenTransportJournal.cleanReleased(directory, row,
                    path -> calls.incrementAndGet() == interruptedAt
                            ? DirectorySync.Outcome.UNSUPPORTED : DirectorySync.Outcome.FORCED));
            assertEquals(barrier, calls.get());
            try (var remaining = Files.list(directory)) {
                assertEquals(8 - barrier, remaining.count());
            }
            assertEquals(java.util.List.of(row),
                    CitizenTransportRecovery.reconcile(directory, domain.limits(), java.util.List.of(row)));
            assertTrue(domain.ownsWorker(row.worker()));
            assertSame(ticket, domain.current(row.order().id()).orElseThrow());
            assertTrue(domain.holdPublication(ticket, CitizenTransportOrders.Transfer.DEPOSIT).isEmpty());

            var receipt = CitizenTransportJournal.cleanReleased(directory, row, sync);
            assertEquals(directory.toAbsolutePath().normalize(), receipt.worldRoot());
            assertEquals(row, receipt.released());
            assertTrue(domain.retireReleased(ticket, receipt));
            assertFalse(domain.retireReleased(ticket, receipt));
            assertFalse(domain.ownsWorker(row.worker()));
            assertTrue(CitizenTransportRecovery.reconcile(directory, domain.limits(), domain.snapshot()).isEmpty());
            try (var remaining = Files.list(directory)) {
                assertEquals(0, remaining.count());
            }
        }
    }

    @Test
    void invalidResidualRecordsNeverDeleteAnyOtherEvidence() throws IOException {
        var pickup = selection(4, CitizenTransportOrders.Transfer.PICKUP);
        var deposit = selection(4, CitizenTransportOrders.Transfer.DEPOSIT);
        DirectorySync sync = directory -> DirectorySync.Outcome.FORCED;
        byte[] evidence = {1, 2, 3};
        var row = new CitizenTransportOrders.SavedOrder(deposit.order(), deposit.worker(),
                CitizenTransportOrders.Phase.RELEASE_CONFIRMED);
        for (String scenario : java.util.List.of("missing-admission", "foreign-admission", "receipt-without-intent",
                "short-receipt", "wrong-receipt-digest", "completion-without-receipt", "short-completion",
                "changed-completion", "pickup-completion", "directory")) {
            var directory = Files.createDirectory(root.resolve(scenario));
            var first = CitizenTransportSealing.intentPath(directory, pickup);
            var second = CitizenTransportSealing.intentPath(directory, deposit);
            CitizenTransportJournal.sealForPublication(first, pickup, evidence, sync);
            CitizenTransportJournal.sealForPublication(second, deposit, evidence, sync);
            CitizenTransportJournal.sealCompletion(second, deposit, 5023,
                    CitizenTransportJournal.evidenceIdentity(evidence), sync);
            var admission = CitizenTransportJournal.admissionPath(second);
            var receipt = CitizenTransportJournal.receiptPath(second);
            var completion = CitizenTransportJournal.completionPath(second);
            switch (scenario) {
                case "missing-admission" -> Files.delete(admission);
                case "foreign-admission" -> {
                    Files.delete(admission);
                    CitizenTransportJournal.seal(admission, selection(5, deposit.transfer()), new byte[]{1}, sync);
                }
                case "receipt-without-intent" -> Files.delete(second);
                case "short-receipt" -> {
                    Files.delete(receipt);
                    CitizenTransportJournal.seal(receipt, deposit, new byte[]{1}, sync);
                }
                case "wrong-receipt-digest" -> {
                    Files.delete(receipt);
                    CitizenTransportJournal.seal(receipt, deposit, new byte[32], sync);
                }
                case "completion-without-receipt" -> Files.delete(receipt);
                case "short-completion" -> {
                    Files.delete(completion);
                    CitizenTransportJournal.seal(completion, deposit, new byte[]{1}, sync);
                }
                case "changed-completion" -> {
                    Files.delete(completion);
                    byte[] wrong = java.nio.ByteBuffer.allocate(2 * Integer.BYTES + 32)
                            .putInt(1).putInt(5023).put(new byte[32]).array();
                    CitizenTransportJournal.seal(completion, deposit, wrong, sync);
                }
                case "pickup-completion" -> CitizenTransportJournal.seal(
                        CitizenTransportJournal.completionPath(first), pickup, new byte[]{1}, sync);
                case "directory" -> {
                    Files.delete(completion);
                    Files.createDirectory(completion);
                }
                default -> throw new AssertionError(scenario);
            }
            java.util.List<Path> before;
            try (var files = Files.list(directory)) {
                before = files.sorted().toList();
            }
            var bytes = new java.util.HashMap<Path, byte[]>();
            for (var file : before) {
                if (Files.isRegularFile(file)) bytes.put(file, Files.readAllBytes(file));
            }
            assertThrows(IOException.class, () -> CitizenTransportJournal.cleanReleased(directory, row,
                    path -> fail("invalid residuals must never reach deletion barriers")), scenario);
            try (var files = Files.list(directory)) {
                assertEquals(before, files.sorted().toList(), scenario);
            }
            for (var entry : bytes.entrySet()) {
                assertArrayEquals(entry.getValue(), Files.readAllBytes(entry.getKey()), scenario);
            }
            assertArrayEquals(evidence, CitizenTransportJournal.loadForReview(first, pickup));
        }
    }

    @Test
    void invalidPublicationAndCompletionRequestsDoNotCreateOrReplaceRecords() throws IOException {
        var chosen = selection(4, CitizenTransportOrders.Transfer.DEPOSIT);
        var path = CitizenTransportSealing.intentPath(root, chosen);
        DirectorySync sync = directory -> DirectorySync.Outcome.FORCED;
        for (byte[] invalid : new byte[][]{new byte[0], new byte[CitizenTransportJournal.MAX_EVIDENCE_BYTES + 1]}) {
            assertThrows(IOException.class, () -> CitizenTransportJournal.seal(path, chosen, invalid, sync));
            assertThrows(IOException.class, () -> CitizenTransportJournal.sealForPublication(path, chosen, invalid, sync));
            assertFalse(Files.exists(path));
            assertFalse(Files.exists(CitizenTransportJournal.admissionPath(path)));
        }
        byte[] evidence = {9, 8, 7};
        CitizenTransportJournal.sealForPublication(path, chosen, evidence, sync);
        var target = CitizenTransportJournal.completionPath(path);
        String identity = CitizenTransportJournal.evidenceIdentity(evidence);
        assertThrows(IOException.class, () -> CitizenTransportJournal.sealCompletion(path, chosen, 0, identity, sync));
        assertFalse(Files.exists(target));
        var notReleased = new CitizenTransportOrders.SavedOrder(chosen.order(), chosen.worker(),
                CitizenTransportOrders.Phase.DELIVERY_CONFIRMED);
        assertThrows(IOException.class, () -> CitizenTransportJournal.cleanReleased(root, notReleased,
                directory -> fail("only durable release can start cleanup")));
        CitizenTransportJournal.sealCompletion(path, chosen, 5023, identity, sync);
        var intact = Files.readAllBytes(target);
        assertThrows(IOException.class, () -> CitizenTransportJournal.inspectCompletion(path, chosen, 5024));
        assertThrows(IOException.class, () -> CitizenTransportJournal.sealCompletion(path, chosen, 5023, identity,
                directory -> DirectorySync.Outcome.UNSUPPORTED));
        assertArrayEquals(intact, Files.readAllBytes(target));
        assertEquals(identity, CitizenTransportJournal.inspectCompletion(path, chosen, 5023).evidenceIdentity());
    }


    @Test
    void orphanedEvidenceCannotAcquireAnAdmissionForANewWorker() throws IOException {
        var old = selection(4, CitizenTransportOrders.Transfer.DEPOSIT);
        var replacement = selection(5, CitizenTransportOrders.Transfer.DEPOSIT);
        DirectorySync sync = directory -> DirectorySync.Outcome.FORCED;
        for (String kind : java.util.List.of("admission", "intent", "receipt", "completion")) {
            var directory = Files.createDirectory(root.resolve("orphan-" + kind));
            var path = CitizenTransportSealing.intentPath(directory, old);
            var residual = switch (kind) {
                case "admission" -> CitizenTransportJournal.admissionPath(path);
                case "intent" -> path;
                case "receipt" -> CitizenTransportJournal.receiptPath(path);
                case "completion" -> CitizenTransportJournal.completionPath(path);
                default -> throw new AssertionError(kind);
            };
            CitizenTransportJournal.seal(residual, old, new byte[]{1}, sync);
            var bytes = Files.readAllBytes(residual);
            assertThrows(IOException.class, () -> CitizenTransportJournal.sealForPublication(
                    path, replacement, new byte[]{2}, ignored -> fail("occupied family must not start a write")));
            try (var files = Files.list(directory)) {
                assertEquals(java.util.List.of(residual), files.toList());
            }
            assertArrayEquals(bytes, Files.readAllBytes(residual));
            assertArrayEquals(new byte[]{1}, CitizenTransportJournal.load(residual, old));
            if (!kind.equals("admission")) {
                assertFalse(Files.exists(CitizenTransportJournal.admissionPath(path)));
                assertThrows(IOException.class, () -> CitizenTransportRecovery.reconcile(directory,
                        CitizenTransportOrders.DEFAULT_LIMITS, java.util.List.of()));
            }
        }
    }

    @Test
    void readbackRejectsReplacedPayloadEvenWithValidChecksum() throws IOException {
        var chosen = selection(4, CitizenTransportOrders.Transfer.PICKUP);
        var path = root.resolve("readback");
        var replacement = new byte[]{8, 9};
        var expected = new byte[]{1, 2};
        var failure = assertThrows(IOException.class, () -> CitizenTransportJournal.seal(path, chosen, expected,
                directory -> {
                    Files.delete(path);
                    CitizenTransportJournal.seal(path, chosen, replacement, ignored -> DirectorySync.Outcome.FORCED);
                    return DirectorySync.Outcome.FORCED;
                }));
        assertEquals("Transport journal readback differs", failure.getMessage());
        assertArrayEquals(replacement, CitizenTransportJournal.load(path, chosen));
    }

    @Test
    void invalidAdmissionMarkerCannotAuthorizeReviewEvenWithValidIntentAndReceipt() throws IOException {
        var chosen = selection(4, CitizenTransportOrders.Transfer.DEPOSIT);
        var path = CitizenTransportSealing.intentPath(root, chosen);
        DirectorySync sync = directory -> DirectorySync.Outcome.FORCED;
        byte[] evidence = {3, 5, 7};
        CitizenTransportJournal.sealForPublication(path, chosen, evidence, sync);
        var admission = CitizenTransportJournal.admissionPath(path);
        Files.delete(admission);
        CitizenTransportJournal.seal(admission, chosen, new byte[]{2}, sync);
        byte[] before = Files.readAllBytes(admission);
        var failure = assertThrows(IOException.class, () -> CitizenTransportJournal.loadForReview(path, chosen));
        assertEquals("Invalid transport admission", failure.getMessage());
        assertArrayEquals(evidence, CitizenTransportJournal.load(path, chosen));
        assertArrayEquals(before, Files.readAllBytes(admission));
        assertThrows(IOException.class, () -> CitizenTransportRecovery.reconcile(root,
                CitizenTransportOrders.DEFAULT_LIMITS, java.util.List.of()));
    }

    @Test
    void completionRetryCannotClaimDifferentEvidenceAfterDurabilityBarrier() throws IOException {
        var chosen = selection(4, CitizenTransportOrders.Transfer.DEPOSIT);
        var path = CitizenTransportSealing.intentPath(root, chosen);
        DirectorySync sync = directory -> DirectorySync.Outcome.FORCED;
        byte[] original = {1, 2, 3};
        byte[] changed = {4, 5, 6};
        String identity = CitizenTransportJournal.evidenceIdentity(original);
        String changedIdentity = CitizenTransportJournal.evidenceIdentity(changed);
        CitizenTransportJournal.sealForPublication(path, chosen, original, sync);
        CitizenTransportJournal.sealCompletion(path, chosen, 5023, identity, sync);
        var completion = CitizenTransportJournal.completionPath(path);
        var receipt = CitizenTransportJournal.receiptPath(path);
        var admission = CitizenTransportJournal.admissionPath(path);
        // Fault injection at the host durability boundary: even a complete,
        // internally consistent replacement cannot confirm the old identity.
        var failure = assertThrows(IOException.class, () -> CitizenTransportJournal.sealCompletion(
                path, chosen, 5023, identity, directory -> {
                    Files.delete(completion);
                    Files.delete(receipt);
                    Files.delete(path);
                    Files.delete(admission);
                    CitizenTransportJournal.sealForPublication(path, chosen, changed, sync);
                    CitizenTransportJournal.sealCompletion(path, chosen, 5023, changedIdentity, sync);
                    return DirectorySync.Outcome.FORCED;
                }));
        assertEquals("Transport completion identity changed", failure.getMessage());
        assertEquals(changedIdentity, CitizenTransportJournal.inspectCompletion(path, chosen, 5023).evidenceIdentity());
        assertArrayEquals(changed, CitizenTransportJournal.loadForReview(path, chosen));
    }

    @Test
    void publicationRejectsChangedExpectedBytesAtLastDurabilityBarrier() throws IOException {
        var chosen = selection(4, CitizenTransportOrders.Transfer.PICKUP);
        var path = root.resolve("changed-expected");
        byte[] expected = {1, 2, 3};
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var failure = assertThrows(IOException.class, () -> CitizenTransportJournal.sealForPublication(
                path, chosen, expected, directory -> {
                    if (calls.incrementAndGet() == 3) expected[0] = 9;
                    return DirectorySync.Outcome.FORCED;
                }));
        assertEquals(3, calls.get());
        assertEquals("Transport publication evidence differs", failure.getMessage());
        assertArrayEquals(new byte[]{1, 2, 3}, CitizenTransportJournal.loadForReview(path, chosen));
        assertThrows(IOException.class, () -> CitizenTransportJournal.sealForPublication(path, chosen, expected,
                directory -> fail("retained records must prevent replay")));
    }

    @Test
    void malformedAdmissionHeaderIsRejectedWithoutChangingEvidence() throws IOException {
        var chosen = selection(4, CitizenTransportOrders.Transfer.PICKUP);
        var path = root.resolve("malformed-admission");
        CitizenTransportJournal.sealForPublication(path, chosen, new byte[]{1, 2},
                directory -> DirectorySync.Outcome.FORCED);
        var admission = CitizenTransportJournal.admissionPath(path);
        byte[] original = Files.readAllBytes(admission);
        // Two integers, then four UUIDs, then the UTF length and first identifier byte.
        int identifier = 2 * Integer.BYTES + 8 * Long.BYTES + Short.BYTES;
        for (int offset : new int[]{0, Integer.BYTES, identifier}) {
            byte[] malformed = original.clone();
            malformed[offset] = offset == identifier ? (byte) '!' : (byte) 0x7f;
            Files.write(admission, malformed);
            assertThrows(IOException.class, () -> CitizenTransportJournal.inspectAdmission(
                    path, chosen.order().id(), chosen.transfer()));
            assertArrayEquals(malformed, Files.readAllBytes(admission));
        }
        // The serialized priority is a UTF enum name, not arbitrary metadata.
        byte[] priority = chosen.order().priority().name().getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        int offset = java.util.HexFormat.of().formatHex(original)
                .indexOf(java.util.HexFormat.of().formatHex(priority));
        assertTrue(offset >= 0 && offset % 2 == 0);
        byte[] invalidPriority = original.clone();
        invalidPriority[offset / 2] = (byte) '!';
        Files.write(admission, invalidPriority);
        var failure = assertThrows(IOException.class, () -> CitizenTransportJournal.inspectAdmission(
                path, chosen.order().id(), chosen.transfer()));
        assertInstanceOf(IllegalArgumentException.class, failure.getCause());
        assertArrayEquals(invalidPriority, Files.readAllBytes(admission));
        Files.write(admission, original);
        assertEquals(chosen, CitizenTransportJournal.inspectAdmission(path, chosen.order().id(), chosen.transfer()));
        assertArrayEquals(new byte[]{1, 2}, CitizenTransportJournal.loadForReview(path, chosen));
    }

    @Test
    void boundedReaderRejectsInvalidLengthsBeforeReturningPayload() throws IOException {
        var chosen = selection(4, CitizenTransportOrders.Transfer.PICKUP);
        var path = root.resolve("invalid-length");
        byte[] payload = {4, 8, 15, 16};
        CitizenTransportJournal.seal(path, chosen, payload, directory -> DirectorySync.Outcome.FORCED);
        byte[] original = Files.readAllBytes(path);
        int lengthOffset = original.length - 32 - payload.length - Integer.BYTES;
        byte[] shortRecord = java.util.Arrays.copyOf(original, original.length - payload.length);
        Files.write(path, shortRecord);
        assertThrows(IOException.class, () -> CitizenTransportJournal.load(path, chosen));
        for (int length : new int[]{-1, 0, CitizenTransportJournal.MAX_EVIDENCE_BYTES + 1, payload.length - 1}) {
            byte[] malformed = original.clone();
            java.nio.ByteBuffer.wrap(malformed).putInt(lengthOffset, length);
            Files.write(path, malformed);
            assertThrows(IOException.class, () -> CitizenTransportJournal.load(path, chosen));
            assertArrayEquals(malformed, Files.readAllBytes(path));
        }
        Files.write(path, original);
        assertArrayEquals(payload, CitizenTransportJournal.load(path, chosen));
    }
}
