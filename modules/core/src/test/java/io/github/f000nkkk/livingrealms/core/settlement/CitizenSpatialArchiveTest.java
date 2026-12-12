package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenSpatialArchiveTest {
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId NETHER = new NamespacedId("minecraft", "the_nether");
    private static final UUID HOME = new UUID(0, 1);
    private static final UUID FIRST = new UUID(0, 2);
    private static final UUID SECOND = new UUID(0, 3);

    @TempDir Path directory;

    private static CitizenPosition.State row(UUID id) {
        return new CitizenPosition.State(new CitizenPopulation.Identity(id, HOME), none());
    }

    private static CitizenSpatialArchive.Snapshot snapshot() {
        var placed = new CitizenPosition.State(new CitizenPopulation.Identity(FIRST, HOME),
                some(new BlockPoint(0, 64, 0)), some(new CitizenGenetics.Genome(123L)),
                some(new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, -9000)),
                some(new CitizenLineage.Founder()), 512);
        // Position has crossed zero but migration has not yet been committed.
        return new CitizenSpatialArchive.Snapshot(16, List.of(
                new CitizenSpatialArchive.Partition(some(new CitizenRegion(WORLD, 16, -1, 0)), List.of(placed)),
                new CitizenSpatialArchive.Partition(none(), List.of(row(SECOND))),
                new CitizenSpatialArchive.Partition(some(new CitizenRegion(NETHER, 16, -1, 0)), List.of())));
    }

    @Test
    void preservesLocalityAndAllResidentFieldsWithoutRuntimeHandles() throws IOException {
        var path = directory.resolve("world.lrsp");
        var original = snapshot();
        CitizenSpatialArchive.save(path, original);
        assertEquals(original, CitizenSpatialArchive.load(path));
        var empty = new CitizenSpatialArchive.Snapshot(32, List.of());
        CitizenSpatialArchive.save(path, empty);
        assertEquals(empty, CitizenSpatialArchive.load(path));
    }

    @Test
    void invalidSnapshotsNeverReplaceAValidGeneration() throws IOException {
        var path = directory.resolve("world.lrsp");
        var original = snapshot();
        CitizenSpatialArchive.save(path, original);
        var duplicate = new CitizenSpatialArchive.Partition(none(), List.of(row(FIRST)));
        var wrongWidth = new CitizenSpatialArchive.Partition(some(new CitizenRegion(WORLD, 32, 0, 0)), List.of());
        var longDimension = new CitizenSpatialArchive.Partition(
                some(new CitizenRegion(new NamespacedId("minecraft", "a".repeat(256)), 16, 0, 0)), List.of());
        var tooMany = new ArrayList<CitizenPosition.State>();
        for (int i = 0; i <= CitizenPopulation.MAX_ADMISSION_ROWS; i++) tooMany.add(row(new UUID(1, i)));
        for (var invalid : List.of(
                new CitizenSpatialArchive.Snapshot(0, List.of()),
                new CitizenSpatialArchive.Snapshot(16, List.of(original.partitions().getFirst(), duplicate)),
                new CitizenSpatialArchive.Snapshot(16, List.of(wrongWidth)),
                new CitizenSpatialArchive.Snapshot(16, List.of(longDimension)),
                new CitizenSpatialArchive.Snapshot(16, List.of(new CitizenSpatialArchive.Partition(none(), tooMany))),
                new CitizenSpatialArchive.Snapshot(16, java.util.Collections.nCopies(CitizenSpatialArchive.MAX_PARTITIONS + 1,
                        new CitizenSpatialArchive.Partition(none(), List.of()))))) {
            assertThrows(IOException.class, () -> CitizenSpatialArchive.save(path, invalid));
            assertEquals(original, CitizenSpatialArchive.load(path));
        }
    }

    @Test
    void refusesMalformedHeadersTruncationAndCorruptOuterChecksum() throws IOException {
        var path = directory.resolve("world.lrsp");
        assertThrows(IOException.class, () -> CitizenSpatialArchive.load(path));
        var original = snapshot();
        CitizenSpatialArchive.save(path, original);
        byte[] valid = Files.readAllBytes(path);
        for (int offset : new int[]{0, 4, 8, 12}) {
            byte[] corrupt = valid.clone();
            ByteBuffer.wrap(corrupt).putInt(offset, -1);
            Files.write(path, corrupt);
            assertThrows(IOException.class, () -> CitizenSpatialArchive.load(path));
        }
        byte[] invalidFlag = valid.clone();
        invalidFlag[16] = 9;
        Files.write(path, invalidFlag);
        assertThrows(IOException.class, () -> CitizenSpatialArchive.load(path));
        byte[] checksum = valid.clone();
        checksum[checksum.length - 1] ^= 1;
        Files.write(path, checksum);
        assertThrows(IOException.class, () -> CitizenSpatialArchive.load(path));
        Files.write(path, java.util.Arrays.copyOf(valid, valid.length - 1));
        assertThrows(IOException.class, () -> CitizenSpatialArchive.load(path));
        Files.write(path, java.util.Arrays.copyOf(valid, valid.length + 1));
        assertThrows(IOException.class, () -> CitizenSpatialArchive.load(path));
        Files.write(path, valid);
        assertEquals(original, CitizenSpatialArchive.load(path));
    }
}
