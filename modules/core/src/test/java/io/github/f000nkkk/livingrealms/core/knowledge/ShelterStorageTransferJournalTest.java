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
}
