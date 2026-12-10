package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.zip.CRC32C;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementIntent.Recovery.*;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class ShelterPlacementJournalTest {
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId AIR = new NamespacedId("minecraft", "air");
    private static final NamespacedId STONE = new NamespacedId("minecraft", "stone");
    private static final NamespacedId WOOD = new NamespacedId("minecraft", "oak_planks");
    private static final BlockPoint TARGET = new BlockPoint(2, 64, 3);
    private static final BlockPoint SOURCE = new BlockPoint(0, 64, 0);
    @TempDir Path directory;

    private static ShelterPlacementIntent intent(int index, int slot, int before, int cost,
            NamespacedId dimension, NamespacedId desired, BlockPoint source) {
        return new ShelterPlacementIntent(new UUID(1,2), new UUID(3,4), new UUID(5,6), new Revision(7),
                index, dimension, TARGET, AIR, desired, source, slot, STONE, before, cost);
    }

    private static ShelterPlacementIntent valid() {
        return intent(0, 3, 5, 2, WORLD, STONE, SOURCE);
    }

    @Test
    void recoveryClassifiesBothSidesWithoutGrantingReplay() {
        var value = valid();
        assertEquals(3, value.afterCount());
        assertEquals(UNAVAILABLE, value.classify(none()));
        assertEquals(UNCHANGED, value.classify(some(new ShelterPlacementIntent.Observation(AIR, STONE, 5))));
        assertEquals(APPLIED, value.classify(some(new ShelterPlacementIntent.Observation(STONE, STONE, 3))));
        assertEquals(ITEM_ONLY, value.classify(some(new ShelterPlacementIntent.Observation(AIR, STONE, 3))));
        assertEquals(BLOCK_ONLY, value.classify(some(new ShelterPlacementIntent.Observation(STONE, STONE, 5))));
        assertEquals(CONFLICT, value.classify(some(new ShelterPlacementIntent.Observation(AIR, WOOD, 5))));
        assertEquals(CONFLICT, value.classify(some(new ShelterPlacementIntent.Observation(WOOD, STONE, 5))));
        assertEquals(CONFLICT, value.classify(some(new ShelterPlacementIntent.Observation(AIR, STONE, 4))));
        assertEquals(CONFLICT, value.classify(some(new ShelterPlacementIntent.Observation(STONE, STONE, 4))));
        assertThrows(IllegalArgumentException.class, () -> new ShelterPlacementIntent.Observation(AIR, STONE, -1));
    }

    @Test
    void rejectsInvalidIntentAndOversizedMetadata() {
        assertThrows(IllegalArgumentException.class, () -> intent(-1, 3, 5, 2, WORLD, STONE, SOURCE));
        assertThrows(IllegalArgumentException.class, () -> intent(SampleArchiveCodec.MAX_BLOCKS, 3, 5, 2, WORLD, STONE, SOURCE));
        assertThrows(IllegalArgumentException.class, () -> intent(0, -1, 5, 2, WORLD, STONE, SOURCE));
        assertThrows(IllegalArgumentException.class, () -> intent(0, StorageStockSnapshot.MAX_SLOTS, 5, 2, WORLD, STONE, SOURCE));
        assertThrows(IllegalArgumentException.class, () -> intent(0, 3, 5, 0, WORLD, STONE, SOURCE));
        assertThrows(IllegalArgumentException.class, () -> intent(0, 3, 100, 65, WORLD, STONE, SOURCE));
        assertThrows(IllegalArgumentException.class, () -> intent(0, 3, 1, 2, WORLD, STONE, SOURCE));
        assertThrows(IllegalArgumentException.class, () -> intent(0, 3, 5, 2, WORLD, STONE, TARGET));
        assertThrows(IllegalArgumentException.class, () -> intent(0, 3, 5, 2, WORLD, AIR, SOURCE));
        assertThrows(IllegalArgumentException.class, () -> intent(0, 3, 5, 2,
                new NamespacedId("a".repeat(257), "b"), STONE, SOURCE));
        assertThrows(IllegalArgumentException.class, () -> intent(0, 3, 5, 2,
                new NamespacedId("a", "b".repeat(257)), STONE, SOURCE));
    }

    private static byte[] seal(byte[] bytes) {
        var crc = new CRC32C();
        crc.update(bytes, 0, bytes.length - Integer.BYTES);
        ByteBuffer.wrap(bytes).putInt(bytes.length - Integer.BYTES, (int) crc.getValue());
        return bytes;
    }

    @Test
    void atomicRoundTripAndCorruptRecordsRefused() throws IOException {
        var path = directory.resolve("pending.lrpj");
        ShelterPlacementJournal.save(path, valid());
        assertEquals(valid(), ShelterPlacementJournal.load(path));
        byte[] good = Files.readAllBytes(path);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.save(path, valid()));
        assertArrayEquals(good, Files.readAllBytes(path));
        byte[] bad = good.clone();
        bad[0] ^= 1;
        Files.write(path, bad);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.load(path));
        Files.write(path, seal(bad));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.load(path));
        bad = good.clone();
        ByteBuffer.wrap(bad).putInt(4, 2);
        Files.write(path, seal(bad));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.load(path));
        bad = good.clone();
        ByteBuffer.wrap(bad).putLong(56, -1L);
        Files.write(path, seal(bad));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.load(path));
        bad = good.clone();
        bad[70] = '!';
        Files.write(path, seal(bad));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.load(path));
        byte[] trailing = java.util.Arrays.copyOf(good, good.length + 1);
        Files.write(path, seal(trailing));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.load(path));
        Files.write(path, new byte[0]);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.load(path));
        Files.write(path, new byte[ShelterPlacementJournal.MAX_BYTES + 1]);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.load(path));
        Files.delete(path);
        ShelterPlacementJournal.save(path, valid());
        assertEquals(valid(), ShelterPlacementJournal.load(path));
    }
}
