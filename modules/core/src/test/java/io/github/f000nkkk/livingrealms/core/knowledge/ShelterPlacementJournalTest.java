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
import io.github.f000nkkk.livingrealms.foundation.types.Option;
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

    private static ShelterWorkReservations.PendingStep pending(UUID order, UUID settlement, UUID worker,
            Revision approval, int index, MaterializedShelter.Cell cell,
            Option<PlacementMaterialDemand.Cost> cost) {
        return new ShelterWorkReservations.PendingStep(
                new ShelterConstructionOrder.Step(order, settlement, worker, approval, index, cell), cost);
    }

    @Test
    void journalIntentMatchesOnlyTheExactLogicalReservation() {
        var value = valid();
        var cell = new MaterializedShelter.Cell(TARGET, ShelterPlan.Role.FLOOR, some(STONE));
        var cost = some(new PlacementMaterialDemand.Cost(STONE, 2));
        var order = value.order();
        var settlement = value.settlement();
        var worker = value.worker();
        var approval = value.approval();
        var expected = pending(order, settlement, worker, approval, 0, cell, cost);
        assertTrue(value.matches(expected, WORLD));
        var other = new UUID(9, 9);
        assertFalse(value.matches(pending(other, settlement, worker, approval, 0, cell, cost), WORLD));
        assertFalse(value.matches(pending(order, other, worker, approval, 0, cell, cost), WORLD));
        assertFalse(value.matches(pending(order, settlement, other, approval, 0, cell, cost), WORLD));
        assertFalse(value.matches(pending(order, settlement, worker, new Revision(8), 0, cell, cost), WORLD));
        assertFalse(value.matches(pending(order, settlement, worker, approval, 1, cell, cost), WORLD));
        assertFalse(value.matches(expected, new NamespacedId("minecraft", "the_nether")));
        assertFalse(value.matches(pending(order, settlement, worker, approval, 0,
                new MaterializedShelter.Cell(SOURCE, ShelterPlan.Role.FLOOR, some(STONE)), cost), WORLD));
        assertFalse(value.matches(pending(order, settlement, worker, approval, 0,
                new MaterializedShelter.Cell(TARGET, ShelterPlan.Role.FLOOR, some(WOOD)), cost), WORLD));
        assertFalse(value.matches(pending(order, settlement, worker, approval, 0,
                new MaterializedShelter.Cell(TARGET, ShelterPlan.Role.FLOOR, none()), cost), WORLD));
        assertFalse(value.matches(pending(order, settlement, worker, approval, 0, cell, none()), WORLD));
        assertFalse(value.matches(pending(order, settlement, worker, approval, 0, cell,
                some(new PlacementMaterialDemand.Cost(WOOD, 2))), WORLD));
        assertFalse(value.matches(pending(order, settlement, worker, approval, 0, cell,
                some(new PlacementMaterialDemand.Cost(STONE, 1))), WORLD));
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
    void removalRequiresMatchingIntactRecordAndNeverReplacesUnresolvedIntent() throws IOException {
        var path = directory.resolve("pending.lrpj");
        var expected = valid();
        var different = intent(1, 3, 5, 2, WORLD, STONE, SOURCE);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.remove(path, expected));
        ShelterPlacementJournal.save(path, expected);
        byte[] intact = Files.readAllBytes(path);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.remove(path, different));
        assertArrayEquals(intact, Files.readAllBytes(path));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.save(path, different));
        assertArrayEquals(intact, Files.readAllBytes(path));
        byte[] corrupt = intact.clone();
        corrupt[0] ^= 1;
        Files.write(path, corrupt);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.remove(path, expected));
        assertArrayEquals(corrupt, Files.readAllBytes(path));
        Files.write(path, intact);
        ShelterPlacementJournal.remove(path, expected);
        assertFalse(Files.exists(path));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.remove(path, expected));
        ShelterPlacementJournal.save(path, different);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.remove(path, expected));
        assertEquals(different, ShelterPlacementJournal.load(path));
        ShelterPlacementJournal.remove(path, different);
        assertFalse(Files.exists(path));
    }

    @Test
    void existingDirectoryCannotBeUsedAsAnEmptyJournal() throws IOException {
        var path = Files.createDirectory(directory.resolve("occupied"));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.save(path, valid()));
        assertTrue(Files.isDirectory(path));
    }

    @Test
    void exactExhaustionRecognizesNormalizedEmptySlot() {
        var value = intent(0, 3, 2, 2, WORLD, STONE, SOURCE);
        assertEquals(0, value.afterCount());
        assertEquals(APPLIED, value.classify(some(new ShelterPlacementIntent.Observation(STONE, STONE, 0))));
        assertEquals(ITEM_ONLY, value.classify(some(new ShelterPlacementIntent.Observation(AIR, STONE, 0))));
        assertEquals(BLOCK_ONLY, value.classify(some(new ShelterPlacementIntent.Observation(STONE, STONE, 2))));
        assertEquals(CONFLICT, value.classify(some(new ShelterPlacementIntent.Observation(STONE, WOOD, 0))));
    }

    @Test
    void appliedReceiptsRoundTripWithoutReplacingPendingIntent() throws IOException {
        var pendingPath = directory.resolve("pending.lrpj");
        var checkpointPath = directory.resolve("applied.lrpc");
        var value = valid();
        ShelterPlacementJournal.save(pendingPath, value);
        int maximum = ShelterPlan.MAX_SIDE * ShelterPlan.MAX_SIDE * (ShelterPlan.MAX_WALL_HEIGHT + 2);
        for (int total : new int[]{125, maximum}) {
            var checkpoint = new ShelterWorkReservations.AppliedCheckpoint(value,
                    new ShelterConstructionOrder.Progress(1, total, ShelterConstructionOrder.Status.READY));
            ShelterPlacementJournal.saveCheckpoint(checkpointPath, checkpoint);
            assertEquals(checkpoint, ShelterPlacementJournal.loadCheckpoint(checkpointPath));
            assertEquals(value, ShelterPlacementJournal.load(pendingPath));
            assertThrows(IOException.class, () -> ShelterPlacementJournal.loadCheckpoint(pendingPath));
            assertThrows(IOException.class, () -> ShelterPlacementJournal.load(checkpointPath));
            assertThrows(IOException.class, () -> ShelterPlacementJournal.saveCheckpoint(checkpointPath, checkpoint));
            Files.delete(checkpointPath);
        }
        var last = intent(124, 3, 5, 2, WORLD, STONE, SOURCE);
        var finished = new ShelterWorkReservations.AppliedCheckpoint(last,
                new ShelterConstructionOrder.Progress(125, 125, ShelterConstructionOrder.Status.COMPLETE));
        ShelterPlacementJournal.saveCheckpoint(checkpointPath, finished);
        assertEquals(finished, ShelterPlacementJournal.loadCheckpoint(checkpointPath));
        byte[] good = Files.readAllBytes(checkpointPath);
        byte[] invalid = good.clone();
        ByteBuffer.wrap(invalid).putInt(invalid.length - 2 * Integer.BYTES, 124);
        Files.write(checkpointPath, seal(invalid));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadCheckpoint(checkpointPath));
        Files.write(checkpointPath, good);
        assertEquals(finished, ShelterPlacementJournal.loadCheckpoint(checkpointPath));
    }

    @Test
    void rejectsImpossibleAppliedProgressBeforeCreatingReceipt() {
        var path = directory.resolve("applied.lrpc");
        var value = valid();
        int maximum = ShelterPlan.MAX_SIDE * ShelterPlan.MAX_SIDE * (ShelterPlan.MAX_WALL_HEIGHT + 2);
        for (var progress : java.util.List.of(
                new ShelterConstructionOrder.Progress(0, 125, ShelterConstructionOrder.Status.READY),
                new ShelterConstructionOrder.Progress(1, 0, ShelterConstructionOrder.Status.COMPLETE),
                new ShelterConstructionOrder.Progress(1, maximum + 1, ShelterConstructionOrder.Status.READY),
                new ShelterConstructionOrder.Progress(1, 125, ShelterConstructionOrder.Status.BLOCKED),
                new ShelterConstructionOrder.Progress(1, 125, ShelterConstructionOrder.Status.COMPLETE))) {
            var checkpoint = new ShelterWorkReservations.AppliedCheckpoint(value, progress);
            assertThrows(IllegalArgumentException.class, () -> ShelterPlacementJournal.saveCheckpoint(path, checkpoint));
            assertFalse(Files.exists(path));
        }
    }

    @Test
    void startupEvidenceDistinguishesAbsencePartialEffectsAndContradictoryReceipts() throws IOException {
        var pendingPath = directory.resolve("pending.lrpj");
        var receiptPath = directory.resolve("applied.lrpc");
        var value = valid();
        var checkpoint = new ShelterWorkReservations.AppliedCheckpoint(value,
                new ShelterConstructionOrder.Progress(1, 125, ShelterConstructionOrder.Status.READY));
        var empty = ShelterPlacementJournal.readRecovery(pendingPath, receiptPath);
        assertTrue(empty.pending().isNone());
        assertTrue(empty.receipt().isNone());
        assertEquals(ShelterPlacementJournal.RecoveryAssessment.NO_RECORDS, empty.assess(none()));
        ShelterPlacementJournal.saveCheckpoint(receiptPath, checkpoint);
        var orphan = ShelterPlacementJournal.readRecovery(pendingPath, receiptPath);
        assertEquals(checkpoint, orphan.receipt().toOptional().orElseThrow());
        assertEquals(ShelterPlacementJournal.RecoveryAssessment.ORPHAN_RECEIPT, orphan.assess(none()));
        Files.delete(receiptPath);

        ShelterPlacementJournal.save(pendingPath, value);
        var pending = ShelterPlacementJournal.readRecovery(pendingPath, receiptPath);
        assertEquals(value, pending.pending().toOptional().orElseThrow());
        assertTrue(pending.receipt().isNone());
        var unchanged = some(new ShelterPlacementIntent.Observation(AIR, STONE, 5));
        var applied = some(new ShelterPlacementIntent.Observation(STONE, STONE, 3));
        var itemOnly = some(new ShelterPlacementIntent.Observation(AIR, STONE, 3));
        var blockOnly = some(new ShelterPlacementIntent.Observation(STONE, STONE, 5));
        var conflict = some(new ShelterPlacementIntent.Observation(STONE, WOOD, 3));
        assertEquals(ShelterPlacementJournal.RecoveryAssessment.UNCHANGED_NO_RECEIPT, pending.assess(unchanged));
        assertEquals(ShelterPlacementJournal.RecoveryAssessment.APPLIED_NO_RECEIPT, pending.assess(applied));
        assertEquals(ShelterPlacementJournal.RecoveryAssessment.ITEM_ONLY, pending.assess(itemOnly));
        assertEquals(ShelterPlacementJournal.RecoveryAssessment.BLOCK_ONLY, pending.assess(blockOnly));
        assertEquals(ShelterPlacementJournal.RecoveryAssessment.CONFLICT, pending.assess(conflict));
        assertEquals(ShelterPlacementJournal.RecoveryAssessment.UNAVAILABLE, pending.assess(none()));

        ShelterPlacementJournal.saveCheckpoint(receiptPath, checkpoint);
        var matched = ShelterPlacementJournal.readRecovery(pendingPath, receiptPath);
        assertEquals(checkpoint, matched.receipt().toOptional().orElseThrow());
        assertEquals(ShelterPlacementJournal.RecoveryAssessment.APPLIED_MATCHING_RECEIPT, matched.assess(applied));
        assertEquals(ShelterPlacementJournal.RecoveryAssessment.UNAVAILABLE, matched.assess(none()));
        for (var observation : java.util.List.of(unchanged, itemOnly, blockOnly, conflict)) {
            assertEquals(ShelterPlacementJournal.RecoveryAssessment.RECEIPT_DISAGREES_WITH_WORLD,
                    matched.assess(observation));
        }
        Files.delete(receiptPath);
        var other = intent(1, 3, 5, 2, WORLD, STONE, SOURCE);
        ShelterPlacementJournal.saveCheckpoint(receiptPath, new ShelterWorkReservations.AppliedCheckpoint(other,
                new ShelterConstructionOrder.Progress(2, 125, ShelterConstructionOrder.Status.READY)));
        var mismatched = ShelterPlacementJournal.readRecovery(pendingPath, receiptPath);
        assertEquals(ShelterPlacementJournal.RecoveryAssessment.DIFFERENT_INTENT, mismatched.assess(applied));
        assertEquals(ShelterPlacementJournal.RecoveryAssessment.DIFFERENT_INTENT, mismatched.assess(none()));
        assertEquals(value, ShelterPlacementJournal.load(pendingPath));
        assertEquals(other, ShelterPlacementJournal.loadCheckpoint(receiptPath).intent());
    }

    @Test
    void recoveryReadNeverTreatsDamagedOrWrongFormatRecordsAsMissing() throws IOException {
        var pendingPath = directory.resolve("pending.lrpj");
        var receiptPath = directory.resolve("applied.lrpc");
        Files.write(pendingPath, new byte[0]);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.readRecovery(pendingPath, receiptPath));
        Files.delete(pendingPath);
        ShelterPlacementJournal.save(pendingPath, valid());
        Files.write(receiptPath, new byte[0]);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.readRecovery(pendingPath, receiptPath));
        Files.delete(receiptPath);
        ShelterPlacementJournal.save(receiptPath, valid());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.readRecovery(pendingPath, receiptPath));
        Files.delete(receiptPath);
        Files.createDirectory(receiptPath);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.readRecovery(pendingPath, receiptPath));
        assertEquals(valid(), ShelterPlacementJournal.load(pendingPath));
        assertTrue(Files.isDirectory(receiptPath));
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
