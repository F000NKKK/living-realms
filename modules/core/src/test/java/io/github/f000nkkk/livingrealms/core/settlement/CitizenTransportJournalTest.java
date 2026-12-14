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
        DirectorySync sync = directory -> calls.incrementAndGet() == 1
                ? DirectorySync.Outcome.FORCED : DirectorySync.Outcome.UNSUPPORTED;
        assertThrows(IOException.class, () -> CitizenTransportJournal.sealForPublication(
                path, chosen, new byte[]{1}, sync));
        assertEquals(2, calls.get());
        assertTrue(Files.exists(path));
        var receipt = CitizenTransportJournal.receiptPath(path);
        assertTrue(Files.exists(receipt));
        byte[] originalReceipt = Files.readAllBytes(receipt);
        Files.delete(path);
        assertThrows(IOException.class, () -> CitizenTransportJournal.sealForPublication(
                path, chosen, new byte[]{2}, directory -> DirectorySync.Outcome.FORCED));
        assertArrayEquals(originalReceipt, Files.readAllBytes(receipt));
        assertThrows(IOException.class, () -> CitizenTransportJournal.loadForReview(path, chosen));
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
