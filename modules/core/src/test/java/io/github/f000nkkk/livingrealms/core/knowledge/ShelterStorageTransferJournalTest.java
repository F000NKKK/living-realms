package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class ShelterStorageTransferJournalTest {
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final DirectorySync FORCED = ignored -> DirectorySync.Outcome.FORCED;

    private static ShelterStorageRelocation.Site barrel(int x) {
        var at = new BlockPoint(x, 64, 0);
        return new ShelterStorageRelocation.Site(new NamespacedId("minecraft", "barrel"), new Cuboid(at, at), 27);
    }

    private static ShelterStorageTransferJournal.Selection selection(int ordinal, int destinationSlot) {
        var stack = new ShelterStorageRelocation.Stack(new NamespacedId("minecraft", "stone"), 64, "ab".repeat(32));
        return new ShelterStorageTransferJournal.Selection(new UUID(1, 2), new Revision(9), WORLD, ordinal,
                new ShelterStorageRelocation.SlotMove(barrel(0), 2, barrel(4), destinationSlot, stack));
    }

    @Test
    void exactSelectedBytesSurviveAndCannotBeReplaced(@TempDir Path temp) throws IOException {
        var file = temp.resolve("stack.lrsm");
        var selected = selection(1, 3);
        byte[] stack = {6, 12, 8, 24};
        var identity = ShelterStorageTransferJournal.publish(file, selected, stack, FORCED);
        assertArrayEquals(stack, ShelterStorageTransferJournal.load(file, selected, identity));
        assertThrows(IOException.class, () -> ShelterStorageTransferJournal.load(file, selection(0, 3), identity));
        assertThrows(IOException.class, () -> ShelterStorageTransferJournal.load(file, selection(1, 4), identity));
        var wrongWorld = new ShelterStorageTransferJournal.Selection(selected.order(), selected.approval(),
                new NamespacedId("minecraft", "the_nether"), selected.ordinal(), selected.move());
        assertThrows(IOException.class, () -> ShelterStorageTransferJournal.load(file, wrongWorld, identity));
        assertThrows(IOException.class, () -> ShelterStorageTransferJournal.publish(file, selected, new byte[]{1}, FORCED));
        assertArrayEquals(stack, ShelterStorageTransferJournal.load(file, selected, identity));
        var bytes = Files.readAllBytes(file);
        Files.write(file, java.util.Arrays.copyOf(bytes, bytes.length - 1));
        assertThrows(IOException.class, () -> ShelterStorageTransferJournal.load(file, selected, identity));
    }

    @Test
    void failuresNeverReleaseAReplacementOrAcceptAnUnpoweredRecord(@TempDir Path temp) {
        var file = temp.resolve("stack.lrsm");
        var selected = selection(3, 5);
        assertThrows(IOException.class, () -> ShelterStorageTransferJournal.publish(
                file, selected, new byte[ShelterStorageTransferJournal.MAX_STACK_BYTES + 1], FORCED));
        assertFalse(Files.exists(file));
        assertThrows(IOException.class, () -> ShelterStorageTransferJournal.publish(
                file, selected, new byte[]{0}, path -> DirectorySync.Outcome.UNSUPPORTED));
        assertTrue(Files.isRegularFile(file));
        assertThrows(IOException.class, () -> ShelterStorageTransferJournal.publish(file, selected, new byte[]{1}, FORCED));
        assertThrows(IOException.class, () -> ShelterStorageTransferJournal.load(file, selected, "0".repeat(64)));
    }

    @Test
    void refusesInvalidSelectionAndOversizedIdentifiersBeforeOpeningTheFile(@TempDir Path temp) throws IOException {
        int limit = 2 * StorageStockSnapshot.MAX_SLOTS;
        assertThrows(IllegalArgumentException.class, () -> selection(-1, 3));
        assertThrows(IllegalArgumentException.class, () -> selection(limit, 3));
        var selected = selection(limit - 1, 3);
        var file = temp.resolve("bounded.lrsm");
        assertThrows(IOException.class, () -> ShelterStorageTransferJournal.publish(
                file, selected, new byte[0], path -> fail("empty stack must not reach directory sync")));
        assertFalse(Files.exists(file));

        // Both components are individually valid metadata, but their joined ID exceeds the journal limit.
        var tooLongId = new NamespacedId("a".repeat(256), "b".repeat(256));
        var oversized = new ShelterStorageTransferJournal.Selection(selected.order(), selected.approval(),
                tooLongId, selected.ordinal(), selected.move());
        assertThrows(IOException.class, () -> ShelterStorageTransferJournal.publish(
                file, oversized, new byte[]{1}, path -> fail("invalid header must not reach directory sync")));
        assertFalse(Files.exists(file));

        var maximum = new byte[ShelterStorageTransferJournal.MAX_STACK_BYTES];
        maximum[0] = 9;
        maximum[maximum.length - 1] = 7;
        var identity = ShelterStorageTransferJournal.publish(file, selected, maximum, FORCED);
        assertArrayEquals(maximum, ShelterStorageTransferJournal.load(file, selected, identity));
    }

    @Test
    void rejectsMalformedLengthsEvenWithMatchingDigestAndLeavesEvidenceIntact(@TempDir Path temp)
            throws IOException, java.security.NoSuchAlgorithmException {
        var file = temp.resolve("malformed.lrsm");
        var selected = selection(0, 3);
        assertThrows(IOException.class, () -> ShelterStorageTransferJournal.load(file, selected, "0".repeat(64)));
        assertThrows(IOException.class, () -> ShelterStorageTransferJournal.load(temp, selected, "0".repeat(64)));
        byte[] stack = {4, 8, 15, 16};
        var originalIdentity = ShelterStorageTransferJournal.publish(file, selected, stack, FORCED);
        byte[] intact = Files.readAllBytes(file);
        int lengthOffset = intact.length - stack.length - Integer.BYTES;
        var digest = java.security.MessageDigest.getInstance("SHA-256");
        for (int size : new int[]{-1, 0, ShelterStorageTransferJournal.MAX_STACK_BYTES + 1,
                stack.length - 1, stack.length + 1}) {
            var malformed = intact.clone();
            java.nio.ByteBuffer.wrap(malformed).putInt(lengthOffset, size);
            Files.write(file, malformed);
            var identity = java.util.HexFormat.of().formatHex(digest.digest(malformed));
            assertThrows(IOException.class, () -> ShelterStorageTransferJournal.load(file, selected, identity));
            assertArrayEquals(malformed, Files.readAllBytes(file));
        }
        var oversized = new byte[2 * ShelterStorageTransferJournal.MAX_STACK_BYTES];
        Files.write(file, oversized);
        var identity = java.util.HexFormat.of().formatHex(digest.digest(oversized));
        assertThrows(IOException.class, () -> ShelterStorageTransferJournal.load(file, selected, identity));
        assertArrayEquals(oversized, Files.readAllBytes(file));

        Files.write(file, intact);
        assertArrayEquals(stack, ShelterStorageTransferJournal.load(file, selected, originalIdentity));
    }

}
