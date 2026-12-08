package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneDefinition;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.AtomicFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class KnowledgeArchiveFileTest {

    private static final UUID ID = new UUID(0, 1);
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId TYPE = new NamespacedId("test", "road");
    private static final SampleBlockState STONE = new SampleBlockState(new NamespacedId("test", "stone"), Map.of());

    @TempDir
    Path directory;

    private static BlockSample sample(NamespacedId world, MemoryBudget budget) {
        var point = new BlockPoint(0, 0, 0);
        var zone = new SpatialZone(ID, new UUID(0, 2), new ZoneDefinition(world, TYPE, new Cuboid(point, point)),
                new Revision(1), new Revision(1), new Revision(1));
        return BlockSample.restore(zone, List.of(STONE), new int[]{0}, 1, 1, budget)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void missingRoundTripAndReplacementPreserveBudgetAndNoTemporaryFiles() throws IOException {
        var path = directory.resolve("knowledge.bin");
        var budget = new MemoryBudget(8);
        assertTrue(KnowledgeArchiveFile.load(path, budget).isOkAnd(value -> value.isNone()));
        try (var repository = new SampleRepository(1)) {
            assertTrue(repository.store(sample(WORLD, budget)).isOk());
            assertTrue(KnowledgeArchiveFile.save(path, repository).isOk());
            try (var restored = KnowledgeArchiveFile.load(path, budget)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })
                    .unwrapOrElse(() -> { throw new AssertionError("Missing archive"); })) {
                assertTrue(restored.stateAt(ID, 0).isSomeAnd(STONE::equals));
                assertEquals(8L, budget.reservedBytes());
            }
            assertEquals(4L, budget.reservedBytes());
            assertTrue(repository.remove(ID));
            assertTrue(KnowledgeArchiveFile.save(path, repository).isOk());
            try (var restored = KnowledgeArchiveFile.load(path, budget)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })
                    .unwrapOrElse(() -> { throw new AssertionError("Missing archive"); })) {
                assertTrue(restored.stateAt(ID, 0).isNone());
            }
        }
        assertEquals(0L, budget.reservedBytes());
        try (var files = Files.list(directory)) {
            assertEquals(List.of(path), files.toList());
        }
    }

    @Test
    void refusalAndIoFailureNeverSilentlyDiscardPreviousArchive() throws IOException {
        var path = directory.resolve("knowledge.bin");
        var budget = new MemoryBudget(8);
        try (var good = new SampleRepository(1); var invalid = new SampleRepository(1)) {
            assertTrue(good.store(sample(WORLD, budget)).isOk());
            assertTrue(KnowledgeArchiveFile.save(path, good).isOk());
            byte[] original = Files.readAllBytes(path);
            assertTrue(invalid.store(sample(new NamespacedId("test", "x".repeat(256)), budget)).isOk());
            var invalidFrame = new KnowledgeArchiveFile.CodecFailure(KnowledgeArchiveCodec.ArchiveError.INVALID_FRAME);
            assertTrue(KnowledgeArchiveFile.save(path, invalid).isErrAnd(invalidFrame::equals));
            assertArrayEquals(original, Files.readAllBytes(path));
            assertTrue(KnowledgeArchiveFile.save(directory.resolve("missing-parent").resolve("file"), good)
                    .isErrAnd(KnowledgeArchiveFile.FileError.IO::equals));
            // An existing directory is not an absent file.
            assertTrue(KnowledgeArchiveFile.load(directory, budget)
                    .isErrAnd(KnowledgeArchiveFile.FileError.IO::equals));
            var corrupted = original.clone();
            corrupted[corrupted.length - 1] ^= 1;
            Files.write(path, corrupted);
            var checksum = new KnowledgeArchiveFile.CodecFailure(KnowledgeArchiveCodec.ArchiveError.CHECKSUM);
            assertTrue(KnowledgeArchiveFile.load(path, budget).isErrAnd(checksum::equals));
            assertEquals(8L, budget.reservedBytes());
            try (var channel = java.nio.channels.FileChannel.open(path, StandardOpenOption.WRITE)) {
                channel.position(KnowledgeArchiveCodec.MAX_BYTES);
                channel.write(java.nio.ByteBuffer.wrap(new byte[]{1}));
            }
            assertTrue(KnowledgeArchiveFile.load(path, budget)
                    .isErrAnd(KnowledgeArchiveFile.FileError.SIZE::equals));
            assertEquals(8L, budget.reservedBytes());
        }
        assertEquals(0L, budget.reservedBytes());
    }

    @Test
    void sharedAtomicWriterPreservesOldBytesAndCleansFailedWrite() throws IOException {
        var path = directory.resolve("archive.bin");
        byte[] original = {1, 2, 3};
        AtomicFile.replace(path, output -> output.write(original));
        assertThrows(IOException.class, () -> AtomicFile.replace(path, output -> {
            output.write(9);
            throw new IOException("fixture");
        }));
        assertArrayEquals(original, Files.readAllBytes(path));
        assertThrows(NullPointerException.class, () -> AtomicFile.replace(null, output -> {}));
        assertThrows(NullPointerException.class, () -> AtomicFile.replace(path, null));
        assertThrows(NullPointerException.class, () -> KnowledgeArchiveFile.load(null, new MemoryBudget(4)));
        assertThrows(NullPointerException.class, () -> KnowledgeArchiveFile.load(path, null));
        assertThrows(NullPointerException.class, () -> KnowledgeArchiveFile.save(null, null));
        assertThrows(NullPointerException.class, () -> KnowledgeArchiveFile.save(path, null));
        assertThrows(NullPointerException.class, () -> new KnowledgeArchiveFile.CodecFailure(null));
        try (var files = Files.list(directory)) {
            assertEquals(List.of(path), files.toList());
        }
    }
}
