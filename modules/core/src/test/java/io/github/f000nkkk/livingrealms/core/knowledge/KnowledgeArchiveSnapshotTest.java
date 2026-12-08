package io.github.f000nkkk.livingrealms.core.knowledge;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneDefinition;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.*;

final class KnowledgeArchiveSnapshotTest {

    private static final UUID ID = new UUID(0, 1);
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId TYPE = new NamespacedId("test", "road");
    private static final SampleBlockState STATE = new SampleBlockState(new NamespacedId("test", "stone"), Map.of());

    @TempDir
    Path directory;

    private static BlockSample sample(UUID id, NamespacedId world, List<SampleBlockState> palette, MemoryBudget budget) {
        var point = new BlockPoint(0, 0, 0);
        var source = new SpatialZone(id, new UUID(0, 2), new ZoneDefinition(world, TYPE, new Cuboid(point, point)),
                new Revision(1), new Revision(1), new Revision(0));
        return BlockSample.restore(source, palette, new int[]{0}, 1, palette.size(), budget)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void workerWritesCapturedBytesAfterLiveRepositoryChangesAndCloses() throws Exception {
        var cells = new MemoryBudget(4);
        var parent = new MemoryBudget(4096);
        var staging = parent.child(4096);
        var path = directory.resolve("knowledge.lrkr");
        byte[] expected;
        KnowledgeArchiveSnapshot captured;
        try (var repository = SampleRepository.persistent()) {
            assertTrue(repository.store(sample(ID, WORLD, List.of(STATE), cells)).isOk());
            expected = KnowledgeArchiveCodec.encode(repository)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var tight = new MemoryBudget(expected.length - 1L);
            assertTrue(KnowledgeArchiveSnapshot.capture(repository, tight)
                    .isErrAnd(KnowledgeArchiveCodec.ArchiveError.MEMORY_CAPACITY::equals));
            assertEquals(0L, tight.reservedBytes());
            captured = KnowledgeArchiveSnapshot.capture(repository, staging)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(expected.length, captured.byteSize());
            assertEquals(expected.length, parent.reservedBytes());
            assertEquals(1L, staging.snapshot().activeReservations());
            assertTrue(repository.remove(ID));
        }
        assertEquals(0L, cells.reservedBytes());
        try (captured) {
            var task = new FutureTask<>(() -> {
                assertTrue(captured.write(directory.resolve("missing").resolve("file"))
                        .isErrAnd(KnowledgeArchiveFile.FileError.IO::equals));
                assertEquals(expected.length, staging.reservedBytes());
                assertTrue(captured.write(path).isOk());
                assertEquals(expected.length, staging.reservedBytes());
                captured.close();
                return true;
            });
            new Thread(task).start();
            assertTrue(task.get(5, TimeUnit.SECONDS));
            assertArrayEquals(expected, Files.readAllBytes(path));
            assertEquals(0L, parent.reservedBytes());
            assertEquals(0L, staging.snapshot().activeReservations());
            assertTrue(captured.write(path).isErrAnd(KnowledgeArchiveFile.FileError.CLOSED::equals));
            assertThrows(NullPointerException.class, () -> captured.write(null));
        }
        assertEquals(0L, parent.reservedBytes());
    }

    @Test
    void emptyAndInvalidArchivesAndFailedEncodingLeaveNoReservations() {
        var budget = new MemoryBudget(64);
        try (var empty = new SampleRepository(1)) {
            try (var snapshot = KnowledgeArchiveSnapshot.capture(empty, budget)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                assertEquals(16L, snapshot.byteSize());
                assertEquals(16L, budget.reservedBytes());
            }
            assertThrows(NullPointerException.class, () -> KnowledgeArchiveSnapshot.capture(null, budget));
            assertThrows(NullPointerException.class, () -> KnowledgeArchiveSnapshot.capture(empty, null));
        }
        assertEquals(0L, budget.reservedBytes());
        var cells = new MemoryBudget(4);
        try (var invalid = new SampleRepository(1)) {
            assertTrue(invalid.store(sample(ID, new NamespacedId("test", "x".repeat(256)), List.of(STATE), cells)).isOk());
            assertTrue(KnowledgeArchiveSnapshot.capture(invalid, budget)
                    .isErrAnd(KnowledgeArchiveCodec.ArchiveError.INVALID_FRAME::equals));
        }
        assertEquals(0L, cells.reservedBytes());
        var reservation = budget.reserve(16).unwrapOrElse(error -> { throw new AssertionError(error); });
        assertTrue(KnowledgeArchiveSnapshot.encode(reservation, () -> err(KnowledgeArchiveCodec.ArchiveError.INVALID_FRAME))
                .isErrAnd(KnowledgeArchiveCodec.ArchiveError.INVALID_FRAME::equals));
        assertEquals(0L, budget.reservedBytes());
        assertTrue(reservation.isClosed());
    }

    @Test
    void preflightRejectsCountAndAggregateLimitsBeforeAllocatingCheckpoint() {
        var staging = new MemoryBudget(KnowledgeArchiveCodec.MAX_BYTES);
        var cells = new MemoryBudget((KnowledgeArchiveCodec.MAX_SAMPLES + 1L) * 4);
        try (var repository = new SampleRepository(KnowledgeArchiveCodec.MAX_SAMPLES + 1)) {
            for (int i = 0; i <= KnowledgeArchiveCodec.MAX_SAMPLES; i++) {
                assertTrue(repository.store(sample(new UUID(0, i), WORLD, List.of(STATE), cells)).isOk());
            }
            assertTrue(KnowledgeArchiveSnapshot.capture(repository, staging)
                    .isErrAnd(KnowledgeArchiveCodec.ArchiveError.LIMIT::equals));
        }
        assertEquals(0L, staging.peakBytes());
        // Share immutable palette metadata across nine large frames; encoded total exceeds 32 MiB.
        var properties = new java.util.HashMap<String, String>();
        for (int i = 0; i < SampleBlockState.MAX_PROPERTIES; i++) {
            properties.put(i + "€".repeat(125), "€".repeat(128));
        }
        var palette = new ArrayList<SampleBlockState>();
        for (int i = 0; i < SampleArchiveCodec.MAX_PALETTE; i++) {
            palette.add(new SampleBlockState(new NamespacedId("test", "block" + i), properties));
        }
        try (var repository = new SampleRepository(9)) {
            for (int i = 0; i < 9; i++) {
                assertTrue(repository.store(sample(new UUID(1, i), WORLD, palette, cells)).isOk());
            }
            assertTrue(KnowledgeArchiveSnapshot.capture(repository, staging)
                    .isErrAnd(KnowledgeArchiveCodec.ArchiveError.LIMIT::equals));
        }
        assertEquals(0L, staging.peakBytes());
        assertEquals(0L, cells.reservedBytes());
    }
}
