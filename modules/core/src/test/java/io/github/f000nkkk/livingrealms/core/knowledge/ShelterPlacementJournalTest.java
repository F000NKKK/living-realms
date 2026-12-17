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
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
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

    private static ShelterPlacementJournal.SavedPlan archivedPlan() {
        var origin = new BlockPoint(-17, 70, 29);
        var plot = new io.github.f000nkkk.livingrealms.core.spatial.Cuboid(origin, new BlockPoint(-9, 80, 39));
        var geometry = ShelterPlan.create(origin, 6, 7, 4, plot).ok().toOptional().orElseThrow();
        var family = new NamespacedId("livingrealms", "material/mineral");
        var pref = new MaterializedShelter.Preference(family, java.util.Set.of());
        var tags = java.util.Set.of(new NamespacedId("livingrealms", "construction/floor"),
                new NamespacedId("livingrealms", "construction/wall"),
                new NamespacedId("livingrealms", "construction/roof"));
        var accent = new NamespacedId("minecraft", "brick");
        var plan = MaterializedShelter.create(geometry, pref, pref, pref, java.util.List.of(
                new ConstructionPalette.Candidate(STONE, family, tags, 300, true),
                new ConstructionPalette.Candidate(accent, family, tags, 100, true)))
                .ok().toOptional().orElseThrow();
        var requirements = ShelterMaterialRequirements.resolve(plan, state -> some(
                new PlacementMaterialDemand.Cost(STONE, state.block().equals(STONE) ? 2 : 3)),
                new io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget(64)).ok().toOptional().orElseThrow();
        var value = valid();
        return new ShelterPlacementJournal.SavedPlan(value.order(), value.settlement(), value.worker(),
                value.approval(), WORLD, requirements);
    }

    @Test
    void observedBlockIsBoundToOneOrderAndCannotBecomeADebitIntent() throws IOException {
        var plan = archivedPlan();
        var identity = "ab".repeat(32);
        var path = directory.resolve("placement-0.lrpi");
        ShelterPlacementJournal.saveObservedPlacement(path, plan, identity, 0, 0);
        ShelterPlacementJournal.verifyObservedPlacement(path, plan, identity, 0, 0);
        var bytes = Files.readAllBytes(path);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.load(path));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.save(path, valid()));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyObservedPlacement(path, plan, identity, 1, 0));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyObservedPlacement(path, plan, identity, 0, 1));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyObservedPlacement(path, plan, "ba".repeat(32), 0, 0));
        var differentOrder = new ShelterPlacementJournal.SavedPlan(new UUID(9, 0), plan.settlement(), plan.worker(),
                plan.approval(), plan.dimension(), plan.requirements());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyObservedPlacement(path, differentOrder, identity, 0, 0));
        assertArrayEquals(bytes, Files.readAllBytes(path));
        var prior = directory.resolve("placement-1.lrpi");
        ShelterPlacementJournal.save(prior, valid());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveObservedPlacement(prior, plan, identity, 1, 1));
        assertEquals(valid(), ShelterPlacementJournal.load(prior));
    }

    private static ShelterWorkReservations.AppliedCheckpoint receiptAt(ShelterPlacementJournal.SavedPlan plan,
            int index) {
        var req = plan.requirements();
        var cell = req.plan().cellAt(index);
        var cost = req.costAt(index).toOptional().orElseThrow();
        var intent = new ShelterPlacementIntent(plan.order(), plan.settlement(), plan.worker(), plan.approval(),
                index, plan.dimension(), cell.point(), AIR, cell.block().toOptional().orElseThrow(),
                SOURCE, 3, cost.item(), 5, cost.itemsPerCell());
        int total = req.plan().cellCount();
        return new ShelterWorkReservations.AppliedCheckpoint(intent, new ShelterConstructionOrder.Progress(
                index + 1, total, index + 1 == total
                        ? ShelterConstructionOrder.Status.COMPLETE : ShelterConstructionOrder.Status.READY));
    }

    @Test
    void completedCatalogRoundTripsAndRejectsUnsafeOrCorruptSnapshots() throws IOException {
        var plan = archivedPlan();
        var bounds = plan.requirements().plan().geometry().bounds();
        var first = new ShelterWorkReservations.CompletedFootprint(plan.order(), WORLD, bounds);
        var other = new ShelterWorkReservations.CompletedFootprint(new UUID(7, 8),
                new NamespacedId("minecraft", "the_nether"), bounds);
        var adjacent = new ShelterWorkReservations.CompletedFootprint(new UUID(9, 10), WORLD,
                new io.github.f000nkkk.livingrealms.core.spatial.Cuboid(
                        new BlockPoint(100, 64, 100), new BlockPoint(105, 69, 105)));
        var path = directory.resolve("completed.lrbc");
        var entries = new java.util.ArrayList<>(java.util.List.of(first, other, adjacent));
        ShelterPlacementJournal.saveCompletedCatalog(path, entries);
        entries.clear();
        var decoded = ShelterPlacementJournal.loadCompletedCatalog(path);
        assertEquals(java.util.List.of(first, other, adjacent), decoded);
        assertThrows(UnsupportedOperationException.class, () -> decoded.add(first));
        var intact = Files.readAllBytes(path);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveCompletedCatalog(path, java.util.List.of()));
        assertArrayEquals(intact, Files.readAllBytes(path));
        var empty = directory.resolve("empty.lrbc");
        ShelterPlacementJournal.saveCompletedCatalog(empty, java.util.List.of());
        assertTrue(ShelterPlacementJournal.loadCompletedCatalog(empty).isEmpty());

        var tooLarge = new ShelterWorkReservations.CompletedFootprint(new UUID(11, 12), WORLD,
                new io.github.f000nkkk.livingrealms.core.spatial.Cuboid(
                        new BlockPoint(Integer.MIN_VALUE, 0, 0), new BlockPoint(Integer.MAX_VALUE, 0, 0)));
        var longDimension = new ShelterWorkReservations.CompletedFootprint(new UUID(13, 14),
                new NamespacedId("minecraft", "a".repeat(257)), bounds);
        var overlap = new ShelterWorkReservations.CompletedFootprint(new UUID(15, 16), WORLD, bounds);
        var invalid = directory.resolve("invalid.lrbc");
        for (var rejected : java.util.List.of(java.util.List.of(first, first), java.util.List.of(first, overlap),
                java.util.List.of(tooLarge), java.util.List.of(longDimension),
                java.util.Collections.nCopies(ShelterWorkReservations.CAPACITY + 1, first))) {
            assertThrows(IOException.class, () -> ShelterPlacementJournal.saveCompletedCatalog(invalid, rejected));
            assertFalse(Files.exists(invalid));
        }
        var corrupt = intact.clone();
        corrupt[0] ^= 1;
        Files.write(path, corrupt);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadCompletedCatalog(path));
        for (int count : new int[]{-1, ShelterWorkReservations.CAPACITY + 1}) {
            var malformed = intact.clone();
            ByteBuffer.wrap(malformed).putInt(2 * Integer.BYTES, count);
            var crc = new CRC32C();
            crc.update(malformed, 0, malformed.length - Integer.BYTES);
            ByteBuffer.wrap(malformed).putInt(malformed.length - Integer.BYTES, (int) crc.getValue());
            Files.write(path, malformed);
            assertThrows(IOException.class, () -> ShelterPlacementJournal.loadCompletedCatalog(path));
        }
        Files.write(path, intact);
        assertEquals(decoded, ShelterPlacementJournal.loadCompletedCatalog(path));
    }

    @Test
    void recoveryGenerationBindsCatalogAndInventoryToExplicitSelection() throws IOException {
        var plan = archivedPlan();
        var digest = "0".repeat(64);
        var expected = new ShelterPlacementJournal.ExpectedOrders(WORLD, java.util.List.of(plan.order()));
        var footprint = new ShelterWorkReservations.CompletedFootprint(plan.order(), WORLD,
                plan.requirements().plan().geometry().bounds());
        var entries = new java.util.ArrayList<>(java.util.List.of(footprint));
        var generation = new ShelterPlacementJournal.RecoveryGeneration(7, expected, entries, digest);
        entries.clear();
        var path = directory.resolve("generation.lrbg");
        ShelterPlacementJournal.saveRecoveryGeneration(path, generation);
        assertEquals(generation, ShelterPlacementJournal.loadRecoveryGeneration(path, 7, WORLD));
        assertThrows(UnsupportedOperationException.class, () -> generation.completed().clear());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadRecoveryGeneration(path, 8, WORLD));
        var nether = new NamespacedId("minecraft", "the_nether");
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadRecoveryGeneration(path, 7, nether));
        assertThrows(IllegalArgumentException.class, () -> new ShelterPlacementJournal.RecoveryGeneration(0,
                expected, java.util.List.of(), digest));
        var invalid = directory.resolve("invalid.lrbg");
        var foreign = new ShelterWorkReservations.CompletedFootprint(plan.order(), nether, footprint.bounds());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveRecoveryGeneration(invalid,
                new ShelterPlacementJournal.RecoveryGeneration(7, expected, java.util.List.of(foreign), digest)));
        var unknown = new ShelterWorkReservations.CompletedFootprint(new UUID(99, 99), WORLD, footprint.bounds());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveRecoveryGeneration(invalid,
                new ShelterPlacementJournal.RecoveryGeneration(7, expected, java.util.List.of(unknown), digest)));
        assertFalse(Files.exists(invalid));
        var intact = Files.readAllBytes(path);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveRecoveryGeneration(path, generation));
        assertArrayEquals(intact, Files.readAllBytes(path));
        var corrupt = intact.clone();
        corrupt[0] ^= 1;
        Files.write(path, corrupt);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadRecoveryGeneration(path, 7, WORLD));
        // Rewrite the stored order ID with a valid checksum: semantic validation
        // must still reject a catalog whose order is absent from the inventory.
        var mismatched = intact.clone();
        int orderOffset = 2 * Integer.BYTES + Long.BYTES + Short.BYTES
                + WORLD.toString().length() + Integer.BYTES;
        ByteBuffer.wrap(mismatched).putLong(orderOffset, 99L);
        var crc = new CRC32C();
        crc.update(mismatched, 0, mismatched.length - Integer.BYTES);
        ByteBuffer.wrap(mismatched).putInt(mismatched.length - Integer.BYTES, (int) crc.getValue());
        Files.write(path, mismatched);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadRecoveryGeneration(path, 7, WORLD));
        var empty = directory.resolve("empty.lrbg");
        var blank = new ShelterPlacementJournal.RecoveryGeneration(8,
                new ShelterPlacementJournal.ExpectedOrders(WORLD, java.util.List.of()), java.util.List.of(), digest);
        ShelterPlacementJournal.saveRecoveryGeneration(empty, blank);
        assertEquals(blank, ShelterPlacementJournal.loadRecoveryGeneration(empty, 8, WORLD));
    }

    @Test
    void preparationCopiesExactRecordsWithoutSelectingOrOverwriting() throws IOException {
        var root = Files.createDirectory(directory.resolve("generations"));
        var source = Files.createDirectory(directory.resolve("source"));
        var plan = archivedPlan();
        var id = plan.order();
        var expected = new ShelterPlacementJournal.ExpectedOrders(WORLD, java.util.List.of(id));
        var archive = source.resolve(id + ".lrps");
        var receipt = source.resolve(id + ".lrpc");
        var pending = source.resolve(id + ".lrpj");
        var marker = root.resolve("selected.lrbs");
        var firstDir = root.resolve("1");
        assertThrows(IOException.class, () -> ShelterPlacementJournal.prepareRecoveryGeneration(
                root, 0, expected, java.util.List.of(), source));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.prepareRecoveryGeneration(
                root, 1, expected, java.util.List.of(), source));
        assertFalse(Files.exists(firstDir));
        ShelterPlacementJournal.savePlan(archive, plan);
        var firstReceipt = receiptAt(plan, 0);
        ShelterPlacementJournal.saveCheckpoint(receipt, firstReceipt);
        var footprint = new ShelterWorkReservations.CompletedFootprint(id, WORLD,
                plan.requirements().plan().geometry().bounds());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.prepareRecoveryGeneration(
                root, 1, expected, java.util.List.of(footprint), source));
        assertFalse(Files.exists(firstDir));
        ShelterPlacementJournal.save(pending, firstReceipt.intent());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.prepareRecoveryGeneration(
                root, 1, expected, java.util.List.of(), source));
        assertFalse(Files.exists(firstDir));
        ShelterPlacementJournal.remove(pending, firstReceipt.intent());

        var first = ShelterPlacementJournal.prepareRecoveryGeneration(root, 1, expected, java.util.List.of(), source);
        assertFalse(Files.exists(marker));
        assertEquals(first, ShelterPlacementJournal.loadRecoveryGeneration(firstDir.resolve("generation.lrbg"), 1, WORLD));
        var firstArchive = firstDir.resolve("records").resolve(id + ".lrps");
        var firstSavedReceipt = firstDir.resolve("records").resolve(id + ".lrpc");
        assertArrayEquals(Files.readAllBytes(archive), Files.readAllBytes(firstArchive));
        assertArrayEquals(Files.readAllBytes(receipt), Files.readAllBytes(firstSavedReceipt));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.prepareRecoveryGeneration(
                root, 1, expected, java.util.List.of(), source));
        ShelterPlacementJournal.selectRecoveryGeneration(root, WORLD, 0, 1);
        var originalMarker = Files.readAllBytes(marker);
        var originalReceipt = Files.readAllBytes(firstSavedReceipt);

        // Independent source advances; the already selected snapshot remains intact.
        Files.delete(receipt);
        var terminal = receiptAt(plan, plan.requirements().plan().cellCount() - 1);
        ShelterPlacementJournal.saveCheckpoint(receipt, terminal);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.prepareRecoveryGeneration(
                root, 2, expected, java.util.List.of(), source));
        assertFalse(Files.exists(root.resolve("2")));
        var second = ShelterPlacementJournal.prepareRecoveryGeneration(
                root, 2, expected, java.util.List.of(footprint), source);
        assertArrayEquals(originalMarker, Files.readAllBytes(marker));
        assertEquals(first, ShelterPlacementJournal.readSelectedRecovery(root, WORLD).generation());
        assertArrayEquals(originalReceipt, Files.readAllBytes(firstSavedReceipt));
        assertNotEquals(first.archiveDigest(), second.archiveDigest());
        ShelterPlacementJournal.selectRecoveryGeneration(root, WORLD, 1, 2);
        var selected = ShelterPlacementJournal.readSelectedRecovery(root, WORLD);
        assertEquals(second, selected.generation());
        assertTrue(selected.records().incomplete().isEmpty());
        assertEquals(terminal, selected.records().completed().getFirst().evidence().receipt().toOptional().orElseThrow());

        var empty = Files.createDirectory(directory.resolve("empty"));
        var blank = ShelterPlacementJournal.prepareRecoveryGeneration(root, 3,
                new ShelterPlacementJournal.ExpectedOrders(WORLD, java.util.List.of()), java.util.List.of(), empty);
        assertEquals(2L, ShelterPlacementJournal.readSelectedRecovery(root, WORLD).generation().generation());
        ShelterPlacementJournal.selectRecoveryGeneration(root, WORLD, 2, 3);
        assertEquals(blank, ShelterPlacementJournal.readSelectedRecovery(root, WORLD).generation());
    }

    @Test
    void generationCopyReappliesBoundBeforePublishing() throws IOException {
        var source = directory.resolve("source-record");
        var destination = directory.resolve("copied-record");
        byte[] exact = {1, 2, 3};
        Files.write(source, exact);
        ShelterPlacementJournal.copyGenerationRecord(source, destination, exact.length);
        assertArrayEquals(exact, Files.readAllBytes(destination));
        Files.write(source, new byte[]{1, 2, 3, 4});
        assertThrows(IOException.class, () -> ShelterPlacementJournal.copyGenerationRecord(
                source, destination, exact.length));
        assertArrayEquals(exact, Files.readAllBytes(destination));
        var absent = directory.resolve("absent-record");
        assertThrows(IOException.class, () -> ShelterPlacementJournal.copyGenerationRecord(
                source, absent, exact.length));
        assertFalse(Files.exists(absent));
    }

    @Test
    void publicationRequiresSaveProofAndOrderedDirectoryBarriers() throws IOException {
        var root = Files.createDirectory(directory.resolve("publication"));
        var source = Files.createDirectory(directory.resolve("empty-source"));
        var expected = new ShelterPlacementJournal.ExpectedOrders(WORLD, java.util.List.of());
        var first = ShelterPlacementJournal.prepareRecoveryGeneration(root, 1, expected, java.util.List.of(), source);
        var second = ShelterPlacementJournal.prepareRecoveryGeneration(root, 2, expected, java.util.List.of(), source);
        var marker = root.resolve("selected.lrbs");
        var calls = new java.util.ArrayList<Path>();
        var confirmations = new java.util.ArrayList<ShelterPlacementJournal.SelectedRecovery>();
        var authority = new ShelterPlacementJournal.GenerationSaveAuthority() {
            @Override
            public boolean confirmed(ShelterPlacementJournal.SelectedRecovery candidate) {
                confirmations.add(candidate);
                return true;
            }

            @Override
            public void forceDirectory(Path path) {
                calls.add(path);
                if (calls.size() == 4) assertTrue(Files.exists(marker));
                else assertFalse(Files.exists(marker));
            }
        };
        assertThrows(IOException.class, () -> ShelterPlacementJournal.publishRecoveryGeneration(
                root, WORLD, 0, 3, authority));
        assertTrue(calls.isEmpty());
        assertTrue(confirmations.isEmpty());
        ShelterPlacementJournal.publishRecoveryGeneration(root, WORLD, 0, 1, authority);
        assertEquals(java.util.List.of(root.resolve("1/records"), root.resolve("1"), root, root), calls);
        assertEquals(1, confirmations.size());
        assertEquals(first, confirmations.getFirst().generation());
        assertEquals(first, ShelterPlacementJournal.readSelectedRecovery(root, WORLD).generation());
        var original = Files.readAllBytes(marker);

        var refused = new ShelterPlacementJournal.GenerationSaveAuthority() {
            @Override
            public boolean confirmed(ShelterPlacementJournal.SelectedRecovery candidate) {
                assertEquals(second, candidate.generation());
                return false;
            }

            @Override
            public void forceDirectory(Path path) {
                fail("Unconfirmed save requested a directory barrier");
            }
        };
        assertThrows(IOException.class, () -> ShelterPlacementJournal.publishRecoveryGeneration(
                root, WORLD, 1, 2, refused));
        assertArrayEquals(original, Files.readAllBytes(marker));

        for (int failureAt = 1; failureAt <= 4; failureAt++) {
            int failingBarrier = failureAt;
            var count = new java.util.concurrent.atomic.AtomicInteger();
            var failing = new ShelterPlacementJournal.GenerationSaveAuthority() {
                @Override
                public boolean confirmed(ShelterPlacementJournal.SelectedRecovery candidate) {
                    return true;
                }

                @Override
                public void forceDirectory(Path path) throws IOException {
                    if (count.incrementAndGet() == failingBarrier) throw new IOException("fixture barrier failure");
                }
            };
            assertThrows(IOException.class, () -> ShelterPlacementJournal.publishRecoveryGeneration(
                    root, WORLD, 1, 2, failing));
            assertEquals(failureAt, count.get());
            if (failureAt < 4) {
                assertArrayEquals(original, Files.readAllBytes(marker));
                assertEquals(first, ShelterPlacementJournal.readSelectedRecovery(root, WORLD).generation());
            } else {
                // A failed post-publication barrier is not a rollback.
                assertEquals(second, ShelterPlacementJournal.readSelectedRecovery(root, WORLD).generation());
            }
        }
    }

    @Test
    void durablePublicationPreservesApprovedOrdersAndAcknowledgedProgress() throws IOException {
        var root = Files.createDirectory(directory.resolve("generations"));
        var source = Files.createDirectory(directory.resolve("source"));
        var empty = Files.createDirectory(directory.resolve("empty"));
        var plan = archivedPlan();
        var id = plan.order();
        var archive = source.resolve(id + ".lrps");
        var receipt = source.resolve(id + ".lrpc");
        var expected = new ShelterPlacementJournal.ExpectedOrders(WORLD, java.util.List.of(id));
        var old = receiptAt(plan, 1);
        ShelterPlacementJournal.savePlan(archive, plan);
        ShelterPlacementJournal.saveCheckpoint(receipt, old);
        ShelterPlacementJournal.prepareRecoveryGeneration(root, 1, expected, java.util.List.of(), source);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var authority = new ShelterPlacementJournal.GenerationSaveAuthority() {
            @Override
            public boolean confirmed(ShelterPlacementJournal.SelectedRecovery candidate) {
                calls.incrementAndGet();
                return true;
            }

            @Override
            public void forceDirectory(Path path) {}
        };
        ShelterPlacementJournal.publishRecoveryGeneration(root, WORLD, 0, 1, authority);
        var marker = root.resolve("selected.lrbs");
        var original = Files.readAllBytes(marker);

        ShelterPlacementJournal.prepareRecoveryGeneration(root, 2,
                new ShelterPlacementJournal.ExpectedOrders(WORLD, java.util.List.of()), java.util.List.of(), empty);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.publishRecoveryGeneration(root, WORLD, 1, 2, authority));

        Files.delete(receipt);
        ShelterPlacementJournal.saveCheckpoint(receipt, receiptAt(plan, 0));
        ShelterPlacementJournal.prepareRecoveryGeneration(root, 3, expected, java.util.List.of(), source);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.publishRecoveryGeneration(root, WORLD, 1, 3, authority));

        Files.delete(archive);
        Files.delete(receipt);
        var changed = new ShelterPlacementJournal.SavedPlan(id, plan.settlement(), new UUID(70, 71),
                plan.approval(), WORLD, plan.requirements());
        ShelterPlacementJournal.savePlan(archive, changed);
        ShelterPlacementJournal.saveCheckpoint(receipt, receiptAt(changed, 1));
        ShelterPlacementJournal.prepareRecoveryGeneration(root, 4, expected, java.util.List.of(), source);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.publishRecoveryGeneration(root, WORLD, 1, 4, authority));

        Files.delete(archive);
        Files.delete(receipt);
        ShelterPlacementJournal.savePlan(archive, plan);
        var intent = old.intent();
        var differentSlot = new ShelterPlacementIntent(intent.order(), intent.settlement(), intent.worker(),
                intent.approval(), intent.cellIndex(), intent.dimension(), intent.target(), intent.beforeBlock(),
                intent.desiredBlock(), intent.source(), intent.slot() + 1, intent.item(), intent.beforeCount(), intent.cost());
        ShelterPlacementJournal.saveCheckpoint(receipt,
                new ShelterWorkReservations.AppliedCheckpoint(differentSlot, old.progress()));
        ShelterPlacementJournal.prepareRecoveryGeneration(root, 5, expected, java.util.List.of(), source);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.publishRecoveryGeneration(root, WORLD, 1, 5, authority));
        assertEquals(1, calls.get());
        assertArrayEquals(original, Files.readAllBytes(marker));

        Files.delete(receipt);
        ShelterPlacementJournal.saveCheckpoint(receipt, old);
        ShelterPlacementJournal.prepareRecoveryGeneration(root, 6, expected, java.util.List.of(), source);
        ShelterPlacementJournal.publishRecoveryGeneration(root, WORLD, 1, 6, authority);
        assertEquals(6, ShelterPlacementJournal.readSelectedRecovery(root, WORLD).generation().generation());

        Files.delete(receipt);
        var terminal = receiptAt(plan, plan.requirements().plan().cellCount() - 1);
        ShelterPlacementJournal.saveCheckpoint(receipt, terminal);
        var footprint = new ShelterWorkReservations.CompletedFootprint(id, WORLD,
                plan.requirements().plan().geometry().bounds());
        ShelterPlacementJournal.prepareRecoveryGeneration(root, 7, expected, java.util.List.of(footprint), source);
        ShelterPlacementJournal.publishRecoveryGeneration(root, WORLD, 6, 7, authority);
        var selected = ShelterPlacementJournal.readSelectedRecovery(root, WORLD);
        assertEquals(7, selected.generation().generation());
        assertEquals(terminal, selected.records().completed().getFirst().evidence().receipt().toOptional().orElseThrow());
        assertEquals(3, calls.get());
    }

    @Test
    void publicationRejectsEvenValidCandidateReplacementAfterSaveConfirmation() throws IOException {
        var root = Files.createDirectory(directory.resolve("publication"));
        var source = Files.createDirectory(directory.resolve("source"));
        var blank = new ShelterPlacementJournal.ExpectedOrders(WORLD, java.util.List.of());
        var first = ShelterPlacementJournal.prepareRecoveryGeneration(root, 1, blank, java.util.List.of(), source);
        var plan = archivedPlan();
        var id = plan.order();
        var recordDirectory = root.resolve("1/records");
        var generationPath = root.resolve("1/generation.lrbg");
        var authority = new ShelterPlacementJournal.GenerationSaveAuthority() {
            @Override
            public boolean confirmed(ShelterPlacementJournal.SelectedRecovery candidate) throws IOException {
                assertEquals(first, candidate.generation());
                // Simulate a host violating the exclusive immutable-source contract.
                ShelterPlacementJournal.savePlan(recordDirectory.resolve(id + ".lrps"), plan);
                ShelterPlacementJournal.saveCheckpoint(recordDirectory.resolve(id + ".lrpc"), receiptAt(plan, 0));
                var expected = new ShelterPlacementJournal.ExpectedOrders(WORLD, java.util.List.of(id));
                Files.delete(generationPath);
                ShelterPlacementJournal.saveRecoveryGeneration(generationPath,
                        new ShelterPlacementJournal.RecoveryGeneration(1, expected, java.util.List.of(),
                                ShelterRecoveryDirectory.fingerprint(recordDirectory, expected)));
                return true;
            }

            @Override
            public void forceDirectory(Path path) {}
        };
        assertThrows(IOException.class, () -> ShelterPlacementJournal.publishRecoveryGeneration(
                root, WORLD, 0, 1, authority));
        assertFalse(Files.exists(root.resolve("selected.lrbs")));
    }

    @Test
    void selectionCommitsOnlyValidatedGenerationAndNeverFallsBack() throws IOException {
        var root = Files.createDirectory(directory.resolve("generations"));
        var firstDirectory = Files.createDirectory(root.resolve("1"));
        var secondDirectory = Files.createDirectory(root.resolve("2"));
        var firstRecords = Files.createDirectory(firstDirectory.resolve("records"));
        var secondRecords = Files.createDirectory(secondDirectory.resolve("records"));
        var plan = archivedPlan();
        var id = plan.order();
        var expected = new ShelterPlacementJournal.ExpectedOrders(WORLD, java.util.List.of(id));
        for (var records : java.util.List.of(firstRecords, secondRecords)) {
            ShelterPlacementJournal.savePlan(records.resolve(id + ".lrps"), plan);
            ShelterPlacementJournal.saveCheckpoint(records.resolve(id + ".lrpc"), receiptAt(plan, 0));
        }
        var first = new ShelterPlacementJournal.RecoveryGeneration(1, expected, java.util.List.of(),
                ShelterRecoveryDirectory.fingerprint(firstRecords, expected));
        var second = new ShelterPlacementJournal.RecoveryGeneration(2, expected, java.util.List.of(),
                ShelterRecoveryDirectory.fingerprint(secondRecords, expected));
        var firstPath = firstDirectory.resolve("generation.lrbg");
        var secondPath = secondDirectory.resolve("generation.lrbg");
        ShelterPlacementJournal.saveRecoveryGeneration(firstPath, first);
        var marker = root.resolve("selected.lrbs");
        assertThrows(IOException.class, () -> ShelterPlacementJournal.readSelectedRecovery(root, WORLD));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.selectRecoveryGeneration(root, WORLD, -1, 1));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.selectRecoveryGeneration(root, WORLD, 0, 0));
        ShelterPlacementJournal.selectRecoveryGeneration(root, WORLD, 0, 1);
        assertEquals(first, ShelterPlacementJournal.readSelectedRecovery(root, WORLD).generation());
        var originalMarker = Files.readAllBytes(marker);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.selectRecoveryGeneration(root, WORLD, 0, 2));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.selectRecoveryGeneration(root, WORLD, 1, 1));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.selectRecoveryGeneration(root, WORLD, 2, 3));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.selectRecoveryGeneration(root, WORLD, 1, 2));
        assertArrayEquals(originalMarker, Files.readAllBytes(marker));
        ShelterPlacementJournal.saveRecoveryGeneration(secondPath, second);
        var secondReceipt = secondRecords.resolve(id + ".lrpc");
        var receiptBytes = Files.readAllBytes(secondReceipt);
        Files.delete(secondReceipt);
        ShelterPlacementJournal.saveCheckpoint(secondReceipt, receiptAt(plan, 1));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.selectRecoveryGeneration(root, WORLD, 1, 2));
        assertArrayEquals(originalMarker, Files.readAllBytes(marker));
        assertEquals(first, ShelterPlacementJournal.readSelectedRecovery(root, WORLD).generation());
        Files.write(secondReceipt, receiptBytes);

        // A valid candidate cannot conceal corruption of the current selection.
        var firstReceipt = firstRecords.resolve(id + ".lrpc");
        var firstReceiptBytes = Files.readAllBytes(firstReceipt);
        Files.delete(firstReceipt);
        ShelterPlacementJournal.saveCheckpoint(firstReceipt, receiptAt(plan, 1));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.selectRecoveryGeneration(root, WORLD, 1, 2));
        assertArrayEquals(originalMarker, Files.readAllBytes(marker));
        Files.write(firstReceipt, firstReceiptBytes);
        var foreign = new NamespacedId("minecraft", "the_nether");
        assertThrows(IOException.class, () -> ShelterPlacementJournal.readSelectedRecovery(root, foreign));
        ShelterPlacementJournal.selectRecoveryGeneration(root, WORLD, 1, 2);
        var selected = ShelterPlacementJournal.readSelectedRecovery(root, WORLD);
        assertEquals(second, selected.generation());
        assertEquals(1, selected.records().incomplete().size());
        assertEquals(first, ShelterPlacementJournal.loadRecoveryGeneration(firstPath, 1, WORLD));
        var selectedMarker = Files.readAllBytes(marker);
        var secondBytes = Files.readAllBytes(secondPath);
        Files.write(secondPath, Files.readAllBytes(firstPath));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.readSelectedRecovery(root, WORLD));
        Files.write(secondPath, secondBytes);
        Files.delete(secondReceipt);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.readSelectedRecovery(root, WORLD));
        Files.write(secondReceipt, receiptBytes);
        var damaged = selectedMarker.clone();
        damaged[0] ^= 1;
        Files.write(marker, damaged);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.readSelectedRecovery(root, WORLD));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.selectRecoveryGeneration(root, WORLD, 2, 3));
        // Valid CRC but invalid selected generation or digest still fails.
        for (int field : new int[]{0, 1}) {
            var malformed = selectedMarker.clone();
            if (field == 0) ByteBuffer.wrap(malformed).putLong(2 * Integer.BYTES, 0L);
            else malformed[malformed.length - Integer.BYTES - 1] = 'z';
            var crc = new CRC32C();
            crc.update(malformed, 0, malformed.length - Integer.BYTES);
            ByteBuffer.wrap(malformed).putInt(malformed.length - Integer.BYTES, (int) crc.getValue());
            Files.write(marker, malformed);
            assertThrows(IOException.class, () -> ShelterPlacementJournal.readSelectedRecovery(root, WORLD));
        }
        Files.write(marker, selectedMarker);
        assertEquals(second, ShelterPlacementJournal.readSelectedRecovery(root, WORLD).generation());
    }

    @Test
    void selectedGenerationRejectsChangedValidReceiptAndPlanBytes() throws IOException {
        var plan = archivedPlan();
        var id = plan.order();
        var records = Files.createDirectory(directory.resolve("records"));
        var archive = records.resolve(id + ".lrps");
        var receipt = records.resolve(id + ".lrpc");
        ShelterPlacementJournal.savePlan(archive, plan);
        var first = receiptAt(plan, 0);
        ShelterPlacementJournal.saveCheckpoint(receipt, first);
        var expected = new ShelterPlacementJournal.ExpectedOrders(WORLD, java.util.List.of(id));
        var digest = ShelterRecoveryDirectory.fingerprint(records, expected);
        var generation = new ShelterPlacementJournal.RecoveryGeneration(7, expected, java.util.List.of(), digest);
        var path = directory.resolve("bound.lrbg");
        ShelterPlacementJournal.saveRecoveryGeneration(path, generation);
        var selected = ShelterPlacementJournal.loadRecoveryGeneration(path, 7, WORLD);
        assertEquals(1, ShelterRecoveryDirectory.readGeneration(records, selected).incomplete().size());
        var old = Files.readAllBytes(receipt);
        Files.delete(receipt);
        ShelterPlacementJournal.saveCheckpoint(receipt, receiptAt(plan, 1));
        assertEquals(1, ShelterRecoveryDirectory.read(records, WORLD, expected.orders()).incomplete().size());
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.readGeneration(records, selected));
        Files.write(receipt, old);
        assertEquals(digest, ShelterRecoveryDirectory.fingerprint(records, expected));
        assertEquals(1, ShelterRecoveryDirectory.readGeneration(records, selected).incomplete().size());
        assertThrows(IllegalArgumentException.class, () -> new ShelterPlacementJournal.RecoveryGeneration(
                7, expected, java.util.List.of(), "not-a-digest"));
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.digest("not-an-algorithm"));
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.fingerprintRecord(
                ShelterRecoveryDirectory.digest("SHA-256"), archive, 1));
    }

    @Test
    void independentOrderInventoryIsImmutableBoundedAndChecksummed() throws IOException {
        var ids = new java.util.ArrayList<>(java.util.List.of(new UUID(1, 2), new UUID(3, 4)));
        var expected = new ShelterPlacementJournal.ExpectedOrders(WORLD, ids);
        var path = directory.resolve("orders.lrbi");
        ShelterPlacementJournal.saveExpectedOrders(path, expected);
        ids.clear();
        assertEquals(java.util.List.of(new UUID(1, 2), new UUID(3, 4)), expected.orders());
        assertEquals(expected, ShelterPlacementJournal.loadExpectedOrders(path));
        assertThrows(UnsupportedOperationException.class, () -> expected.orders().clear());
        var intact = Files.readAllBytes(path);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveExpectedOrders(path, expected));
        assertArrayEquals(intact, Files.readAllBytes(path));
        var empty = directory.resolve("empty.lrbi");
        var noOrders = new ShelterPlacementJournal.ExpectedOrders(WORLD, java.util.List.of());
        ShelterPlacementJournal.saveExpectedOrders(empty, noOrders);
        assertEquals(noOrders, ShelterPlacementJournal.loadExpectedOrders(empty));
        assertThrows(IllegalArgumentException.class, () -> new ShelterPlacementJournal.ExpectedOrders(
                WORLD, java.util.List.of(new UUID(1, 2), new UUID(1, 2))));
        assertThrows(IllegalArgumentException.class, () -> new ShelterPlacementJournal.ExpectedOrders(
                WORLD, java.util.Collections.nCopies(2 * ShelterWorkReservations.CAPACITY + 1, new UUID(1, 2))));
        assertThrows(IllegalArgumentException.class, () -> new ShelterPlacementJournal.ExpectedOrders(
                new NamespacedId("minecraft", "a".repeat(257)), java.util.List.of()));
        var corrupt = intact.clone();
        corrupt[0] ^= 1;
        Files.write(path, corrupt);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadExpectedOrders(path));
        int countOffset = 2 * Integer.BYTES + Short.BYTES + WORLD.toString().length();
        for (int count : new int[]{-1, 2 * ShelterWorkReservations.CAPACITY + 1}) {
            var bad = intact.clone();
            ByteBuffer.wrap(bad).putInt(countOffset, count);
            var crc = new CRC32C();
            crc.update(bad, 0, bad.length - Integer.BYTES);
            ByteBuffer.wrap(bad).putInt(bad.length - Integer.BYTES, (int) crc.getValue());
            Files.write(path, bad);
            assertThrows(IOException.class, () -> ShelterPlacementJournal.loadExpectedOrders(path));
        }
        Files.write(path, intact);
        assertEquals(expected, ShelterPlacementJournal.loadExpectedOrders(path));
    }

    @Test
    void recoveryDirectoryRejectsWrongReceiptsAndEitherOversizedGroup() throws IOException {
        var seed = archivedPlan();
        var ids = new java.util.ArrayList<UUID>();
        for (int i = 0; i <= ShelterWorkReservations.CAPACITY; i++) {
            var id = new UUID(42, i);
            ids.add(id);
            var plan = new ShelterPlacementJournal.SavedPlan(id, seed.settlement(), seed.worker(),
                    seed.approval(), WORLD, seed.requirements());
            var path = directory.resolve(id + ".lrpc");
            ShelterPlacementJournal.savePlan(directory.resolve(id + ".lrps"), plan);
            ShelterPlacementJournal.saveCheckpoint(path, receiptAt(plan, 0));
        }
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.read(directory, WORLD, ids));
        for (var id : ids) {
            var plan = ShelterPlacementJournal.loadPlan(directory.resolve(id + ".lrps"));
            var path = directory.resolve(id + ".lrpc");
            Files.delete(path);
            ShelterPlacementJournal.saveCheckpoint(path, receiptAt(plan, plan.requirements().plan().cellCount() - 1));
        }
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.read(directory, WORLD, ids));
        var id = ids.removeLast();
        Files.delete(directory.resolve(id + ".lrps"));
        Files.delete(directory.resolve(id + ".lrpc"));
        assertEquals(ShelterWorkReservations.CAPACITY, ShelterRecoveryDirectory.read(directory, WORLD, ids).completed().size());
        var firstId = ids.getFirst();
        var path = directory.resolve(firstId + ".lrpc");
        var plan = ShelterPlacementJournal.loadPlan(directory.resolve(firstId + ".lrps"));
        Files.delete(path);
        ShelterPlacementJournal.saveCheckpoint(path, receiptAt(seed, 0));
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.read(directory, WORLD, ids));
        Files.delete(path);
        var first = receiptAt(plan, 0);
        ShelterPlacementJournal.saveCheckpoint(path, new ShelterWorkReservations.AppliedCheckpoint(first.intent(),
                new ShelterConstructionOrder.Progress(1, first.progress().totalCells() + 1,
                        ShelterConstructionOrder.Status.READY)));
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.read(directory, WORLD, ids));
        Files.delete(path);
        ShelterPlacementJournal.saveCheckpoint(path, first);
        var mixed = ShelterRecoveryDirectory.read(directory, WORLD, ids);
        assertEquals(1, mixed.incomplete().size());
        assertEquals(ShelterWorkReservations.CAPACITY - 1, mixed.completed().size());
    }

    @Test
    void recoveryDirectoryRequiresIndependentExactClearedRecordSet() throws IOException {
        var plan = archivedPlan();
        var id = plan.order();
        var archive = directory.resolve(id + ".lrps");
        var receipt = directory.resolve(id + ".lrpc");
        var pending = directory.resolve(id + ".lrpj");
        var ids = java.util.List.of(id);
        assertTrue(ShelterRecoveryDirectory.read(directory, WORLD, java.util.List.of()).incomplete().isEmpty());
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.read(directory, WORLD, ids));
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.read(directory, WORLD, java.util.List.of(id, id)));
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.read(directory, WORLD,
                java.util.Collections.nCopies(2 * ShelterWorkReservations.CAPACITY + 1, id)));
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.read(directory.resolve("missing"), WORLD, ids));
        ShelterPlacementJournal.savePlan(archive, plan);
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.read(directory, WORLD, ids));
        var first = receiptAt(plan, 0);
        ShelterPlacementJournal.saveCheckpoint(receipt, first);
        var recovered = ShelterRecoveryDirectory.read(directory, WORLD, ids);
        assertEquals(1, recovered.incomplete().size());
        assertEquals(first, recovered.incomplete().getFirst().evidence().receipt().toOptional().orElseThrow());
        assertTrue(recovered.completed().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> recovered.incomplete().clear());
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.read(directory, WORLD, java.util.List.of()));
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.read(directory,
                new NamespacedId("minecraft", "the_nether"), ids));
        ShelterPlacementJournal.save(pending, first.intent());
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.read(directory, WORLD, ids));
        ShelterPlacementJournal.remove(pending, first.intent());
        var extra = directory.resolve("unexpected");
        Files.createDirectory(extra);
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.read(directory, WORLD, ids));
        Files.delete(extra);
        var intact = Files.readAllBytes(receipt);
        Files.delete(receipt);
        Files.createDirectory(receipt);
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.read(directory, WORLD, ids));
        Files.delete(receipt);
        Files.write(receipt, intact);
        var other = new UUID(88, 99);
        var foreignArchive = directory.resolve(other + ".lrps");
        var foreignReceipt = directory.resolve(other + ".lrpc");
        Files.move(archive, foreignArchive);
        Files.move(receipt, foreignReceipt);
        assertThrows(IOException.class, () -> ShelterRecoveryDirectory.read(directory, WORLD, java.util.List.of(other)));
        Files.move(foreignArchive, archive);
        Files.move(foreignReceipt, receipt);
        Files.delete(receipt);
        var finalReceipt = receiptAt(plan, plan.requirements().plan().cellCount() - 1);
        ShelterPlacementJournal.saveCheckpoint(receipt, finalReceipt);
        var terminal = ShelterRecoveryDirectory.read(directory, WORLD, ids);
        assertTrue(terminal.incomplete().isEmpty());
        assertEquals(finalReceipt, terminal.completed().getFirst().evidence().receipt().toOptional().orElseThrow());
    }

    @Test
    void completedCatalogMustMatchIndependentTerminalRecordsBeforeWorldVerification() throws IOException {
        var plan = archivedPlan();
        int last = plan.requirements().plan().cellCount() - 1;
        var receipt = receiptAt(plan, last);
        var terminal = new ShelterPlacementJournal.ApprovedRecovery(plan,
                new ShelterPlacementJournal.RecoveryEvidence(none(), some(receipt)));
        var entry = new ShelterWorkReservations.CompletedFootprint(plan.order(), plan.dimension(),
                plan.requirements().plan().geometry().bounds());
        var path = directory.resolve("catalog.lrbc");
        ShelterPlacementJournal.saveCompletedCatalog(path, java.util.List.of(entry));
        var index = ShelterPlacementJournal.loadCompletedCatalog(path);
        ShelterPlacementJournal.verifyCompletedCatalog(index, java.util.List.of(terminal));
        ShelterPlacementJournal.verifyCompletedCatalog(java.util.List.of(), java.util.List.of());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyCompletedCatalog(
                java.util.List.of(), java.util.List.of(terminal)));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyCompletedCatalog(index, java.util.List.of()));
        var wrong = new ShelterWorkReservations.CompletedFootprint(new UUID(99, 99), entry.dimension(), entry.bounds());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyCompletedCatalog(
                java.util.List.of(wrong), java.util.List.of(terminal)));
        var wrongDimension = new ShelterWorkReservations.CompletedFootprint(entry.order(),
                new NamespacedId("minecraft", "the_nether"), entry.bounds());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyCompletedCatalog(
                java.util.List.of(wrongDimension), java.util.List.of(terminal)));
        var wrongBounds = new ShelterWorkReservations.CompletedFootprint(entry.order(), entry.dimension(),
                new io.github.f000nkkk.livingrealms.core.spatial.Cuboid(TARGET, TARGET));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyCompletedCatalog(
                java.util.List.of(wrongBounds), java.util.List.of(terminal)));
        for (var evidence : java.util.List.of(
                new ShelterPlacementJournal.RecoveryEvidence(none(), none()),
                new ShelterPlacementJournal.RecoveryEvidence(some(receipt.intent()), some(receipt)),
                new ShelterPlacementJournal.RecoveryEvidence(none(), some(receiptAt(plan, 0))))) {
            var invalid = new ShelterPlacementJournal.ApprovedRecovery(plan, evidence);
            assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyCompletedCatalog(
                    index, java.util.List.of(invalid)));
        }
        assertEquals(index, ShelterPlacementJournal.loadCompletedCatalog(path));
    }

    @Test
    void terminalVerificationRequiresClearedExactReceiptAndChecksEveryCell() throws IOException {
        var plan = archivedPlan();
        var archive = directory.resolve("approved.lrps");
        var pending = directory.resolve("pending.lrpj");
        var receipt = directory.resolve("applied.lrpc");
        ShelterPlacementJournal.savePlan(archive, plan);
        ShelterPlacementJournal.PrefixReader neverRead = (dimension, cell) -> fail("unexpected prefix read");
        var missing = ShelterPlacementJournal.readApprovedRecovery(archive, pending, receipt);
        assertTrue(ShelterWorkReservations.verifyCompleted(missing, neverRead)
                .isErrAnd(ShelterWorkReservations.Admission.MISSING_CHECKPOINT::equals));
        var first = receiptAt(plan, 0);
        ShelterPlacementJournal.saveCheckpoint(receipt, first);
        var incomplete = ShelterPlacementJournal.readApprovedRecovery(archive, pending, receipt);
        assertTrue(ShelterWorkReservations.verifyCompleted(incomplete, neverRead)
                .isErrAnd(ShelterWorkReservations.Admission.STALE_PREVIEW::equals));
        Files.delete(receipt);
        int total = plan.requirements().plan().cellCount();
        var terminal = receiptAt(plan, total - 1);
        ShelterPlacementJournal.saveCheckpoint(receipt, terminal);
        ShelterPlacementJournal.save(pending, terminal.intent());
        var unresolved = ShelterPlacementJournal.readApprovedRecovery(archive, pending, receipt);
        assertTrue(ShelterWorkReservations.verifyCompleted(unresolved, neverRead)
                .isErrAnd(ShelterWorkReservations.Admission.UNRESOLVED_JOURNAL::equals));
        ShelterPlacementJournal.remove(pending, terminal.intent());
        var cleared = ShelterPlacementJournal.readApprovedRecovery(archive, pending, receipt);
        var beforeArchive = Files.readAllBytes(archive);
        var beforeReceipt = Files.readAllBytes(receipt);
        var visited = new java.util.ArrayList<MaterializedShelter.Cell>();
        var completed = ShelterWorkReservations.verifyCompleted(cleared, (dimension, cell) -> {
            assertEquals(plan.dimension(), dimension);
            assertEquals(plan.requirements().plan().cellAt(visited.size()), cell);
            visited.add(cell);
            return ShelterPlacementJournal.PrefixObservation.MATCH;
        });
        assertEquals(terminal.progress(), completed.ok().toOptional().orElseThrow());
        assertEquals(total, visited.size());
        assertTrue(visited.stream().anyMatch(cell -> cell.block().isNone()));
        for (var failure : java.util.List.of(ShelterPlacementJournal.PrefixObservation.CONFLICT,
                ShelterPlacementJournal.PrefixObservation.UNAVAILABLE)) {
            var count = new java.util.concurrent.atomic.AtomicInteger();
            var rejected = new ShelterWorkReservations.PrefixRejected(
                    new ShelterPlacementJournal.PrefixCheck(total - 1, failure));
            assertTrue(ShelterWorkReservations.verifyCompleted(cleared, (dimension, cell) ->
                    count.incrementAndGet() == total ? failure : ShelterPlacementJournal.PrefixObservation.MATCH)
                    .isErrAnd(rejected::equals));
            assertEquals(total, count.get());
        }
        var forged = new ShelterPlacementJournal.ApprovedRecovery(plan,
                new ShelterPlacementJournal.RecoveryEvidence(none(), some(
                        new ShelterWorkReservations.AppliedCheckpoint(first.intent(), terminal.progress()))));
        assertTrue(ShelterWorkReservations.verifyCompleted(forged, neverRead)
                .isErrAnd(ShelterWorkReservations.Admission.STALE_PREVIEW::equals));
        var last = terminal.intent();
        var foreign = new ShelterPlacementIntent(new UUID(99, 99), last.settlement(), last.worker(),
                last.approval(), last.cellIndex(), last.dimension(), last.target(), last.beforeBlock(),
                last.desiredBlock(), last.source(), last.slot(), last.item(), last.beforeCount(), last.cost());
        for (var invalid : java.util.List.of(
                new ShelterWorkReservations.AppliedCheckpoint(last, new ShelterConstructionOrder.Progress(
                        total, total + 1, ShelterConstructionOrder.Status.COMPLETE)),
                new ShelterWorkReservations.AppliedCheckpoint(last, new ShelterConstructionOrder.Progress(
                        total - 1, total, ShelterConstructionOrder.Status.COMPLETE)),
                new ShelterWorkReservations.AppliedCheckpoint(foreign, terminal.progress()))) {
            var rejected = new ShelterPlacementJournal.ApprovedRecovery(plan,
                    new ShelterPlacementJournal.RecoveryEvidence(none(), some(invalid)));
            assertTrue(ShelterWorkReservations.verifyCompleted(rejected, neverRead)
                    .isErrAnd(ShelterWorkReservations.Admission.STALE_PREVIEW::equals));
        }
        assertArrayEquals(beforeArchive, Files.readAllBytes(archive));
        assertArrayEquals(beforeReceipt, Files.readAllBytes(receipt));
        assertFalse(Files.exists(pending));
    }

    @Test
    void dimensionBoundInspectionRejectsForeignArchivesBeforeAnyWorldRead() throws IOException {
        var plan = archivedPlan();
        var archive = directory.resolve("approved.lrps");
        var pending = directory.resolve("pending.lrpj");
        var receipt = directory.resolve("applied.lrpc");
        ShelterPlacementJournal.savePlan(archive, plan);
        var foreign = new NamespacedId("minecraft", "the_nether");
        ShelterPlacementJournal.PrefixReader neverPrefix = (dimension, cell) -> fail("unexpected prefix read");
        ShelterPlacementJournal.PendingReader neverPending = intent -> fail("unexpected pending read");
        assertThrows(IOException.class, () -> ShelterPlacementJournal.inspectRecovery(
                archive, pending, receipt, foreign, neverPrefix, neverPending));
        assertEquals(ShelterPlacementJournal.RecoverySequence.EMPTY, ShelterPlacementJournal.inspectRecovery(
                archive, pending, receipt, WORLD, neverPrefix, neverPending).sequence());

        var first = receiptAt(plan, 0);
        ShelterPlacementJournal.saveCheckpoint(receipt, first);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.inspectRecovery(
                archive, pending, receipt, foreign, neverPrefix, neverPending));
        var receiptOnly = ShelterPlacementJournal.inspectRecovery(archive, pending, receipt, WORLD,
                (dimension, cell) -> {
                    assertEquals(WORLD, dimension);
                    assertEquals(plan.requirements().plan().cellAt(0), cell);
                    return ShelterPlacementJournal.PrefixObservation.MATCH;
                }, neverPending);
        assertEquals(ShelterPlacementJournal.RecoverySequence.RECEIPT_ONLY, receiptOnly.sequence());
        assertEquals(some(new ShelterPlacementJournal.PrefixCheck(1,
                ShelterPlacementJournal.PrefixObservation.MATCH)), receiptOnly.prefix());

        ShelterPlacementJournal.save(pending, first.intent());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.inspectRecovery(
                archive, pending, receipt, foreign, neverPrefix, neverPending));
        var matching = ShelterPlacementJournal.inspectRecovery(archive, pending, receipt, WORLD,
                neverPrefix, intent -> {
                    assertEquals(first.intent(), intent);
                    return some(new ShelterPlacementIntent.Observation(
                            intent.desiredBlock(), intent.item(), intent.afterCount()));
                });
        assertEquals(ShelterPlacementJournal.RecoverySequence.MATCHING_RECEIPT, matching.sequence());
        assertEquals(some(APPLIED), matching.pendingState());
        assertEquals(first.intent(), ShelterPlacementJournal.load(pending));
        assertEquals(first, ShelterPlacementJournal.loadCheckpoint(receipt));
    }

    @Test
    void recoveryFindingSeparatesMatchingReceiptFromPredecessorAndPartialEffects() {
        var match = some(new ShelterPlacementJournal.PrefixCheck(2, ShelterPlacementJournal.PrefixObservation.MATCH));
        var conflict = some(new ShelterPlacementJournal.PrefixCheck(1, ShelterPlacementJournal.PrefixObservation.CONFLICT));
        var unavailable = some(new ShelterPlacementJournal.PrefixCheck(1, ShelterPlacementJournal.PrefixObservation.UNAVAILABLE));
        var expected = java.util.Map.of(
                UNCHANGED, ShelterPlacementJournal.RecoveryFinding.PENDING_UNCHANGED,
                APPLIED, ShelterPlacementJournal.RecoveryFinding.APPLIED_WITHOUT_MATCHING_RECEIPT,
                ITEM_ONLY, ShelterPlacementJournal.RecoveryFinding.ITEM_ONLY,
                BLOCK_ONLY, ShelterPlacementJournal.RecoveryFinding.BLOCK_ONLY,
                CONFLICT, ShelterPlacementJournal.RecoveryFinding.PENDING_CONFLICT,
                UNAVAILABLE, ShelterPlacementJournal.RecoveryFinding.UNAVAILABLE);
        for (var sequence : java.util.EnumSet.of(ShelterPlacementJournal.RecoverySequence.FIRST_INTENT,
                ShelterPlacementJournal.RecoverySequence.PREDECESSOR,
                ShelterPlacementJournal.RecoverySequence.MATCHING_RECEIPT)) {
            for (var state : ShelterPlacementIntent.Recovery.values()) {
                var finding = sequence == ShelterPlacementJournal.RecoverySequence.MATCHING_RECEIPT
                        ? switch (state) {
                            case APPLIED -> ShelterPlacementJournal.RecoveryFinding.APPLIED_WITH_MATCHING_RECEIPT;
                            case UNAVAILABLE -> ShelterPlacementJournal.RecoveryFinding.UNAVAILABLE;
                            default -> ShelterPlacementJournal.RecoveryFinding.RECEIPT_DISAGREEMENT;
                        } : expected.get(state);
                assertEquals(finding, new ShelterPlacementJournal.RecoveryInspection(sequence, match, some(state)).finding());
            }
        }
        for (var sequence : java.util.EnumSet.complementOf(java.util.EnumSet.of(
                ShelterPlacementJournal.RecoverySequence.EMPTY, ShelterPlacementJournal.RecoverySequence.CONFLICT))) {
            assertEquals(ShelterPlacementJournal.RecoveryFinding.PREFIX_CONFLICT,
                    new ShelterPlacementJournal.RecoveryInspection(sequence, conflict, none()).finding());
            assertEquals(ShelterPlacementJournal.RecoveryFinding.UNAVAILABLE,
                    new ShelterPlacementJournal.RecoveryInspection(sequence, unavailable, none()).finding());
            assertEquals(ShelterPlacementJournal.RecoveryFinding.INCONSISTENT_EVIDENCE,
                    new ShelterPlacementJournal.RecoveryInspection(sequence, conflict, some(APPLIED)).finding());
            assertEquals(ShelterPlacementJournal.RecoveryFinding.INCONSISTENT_EVIDENCE,
                    new ShelterPlacementJournal.RecoveryInspection(sequence, none(), none()).finding());
            var invalid = some(new ShelterPlacementJournal.PrefixCheck(-1, ShelterPlacementJournal.PrefixObservation.MATCH));
            assertEquals(ShelterPlacementJournal.RecoveryFinding.INCONSISTENT_EVIDENCE,
                    new ShelterPlacementJournal.RecoveryInspection(sequence, invalid, none()).finding());
        }
        var malformedPrefix = some(new ShelterPlacementJournal.PrefixCheck(0, null));
        assertEquals(ShelterPlacementJournal.RecoveryFinding.INCONSISTENT_EVIDENCE,
                new ShelterPlacementJournal.RecoveryInspection(ShelterPlacementJournal.RecoverySequence.FIRST_INTENT,
                        malformedPrefix, none()).finding());
        var empty = ShelterPlacementJournal.RecoverySequence.EMPTY;
        var sequenceConflict = ShelterPlacementJournal.RecoverySequence.CONFLICT;
        var receiptOnly = ShelterPlacementJournal.RecoverySequence.RECEIPT_ONLY;
        assertEquals(ShelterPlacementJournal.RecoveryFinding.NO_RECORDS,
                new ShelterPlacementJournal.RecoveryInspection(empty, none(), none()).finding());
        assertEquals(ShelterPlacementJournal.RecoveryFinding.SEQUENCE_CONFLICT,
                new ShelterPlacementJournal.RecoveryInspection(sequenceConflict, none(), none()).finding());
        assertEquals(ShelterPlacementJournal.RecoveryFinding.VERIFIED_RECEIPT_PREFIX,
                new ShelterPlacementJournal.RecoveryInspection(receiptOnly, match, none()).finding());
        assertEquals(ShelterPlacementJournal.RecoveryFinding.INCONSISTENT_EVIDENCE,
                new ShelterPlacementJournal.RecoveryInspection(empty, match, none()).finding());
        assertEquals(ShelterPlacementJournal.RecoveryFinding.INCONSISTENT_EVIDENCE,
                new ShelterPlacementJournal.RecoveryInspection(sequenceConflict, none(), some(APPLIED)).finding());
        assertEquals(ShelterPlacementJournal.RecoveryFinding.INCONSISTENT_EVIDENCE,
                new ShelterPlacementJournal.RecoveryInspection(receiptOnly, match, some(APPLIED)).finding());
        assertEquals(ShelterPlacementJournal.RecoveryFinding.INCONSISTENT_EVIDENCE,
                new ShelterPlacementJournal.RecoveryInspection(ShelterPlacementJournal.RecoverySequence.FIRST_INTENT,
                        match, none()).finding());
    }

    @Test
    void recoveryInspectionSeparatesRetainedPredecessorFromInvalidSequence() throws IOException {
        var plan = archivedPlan();
        var archive = directory.resolve("approved.lrps");
        var pending = directory.resolve("pending.lrpj");
        var receipt = directory.resolve("applied.lrpc");
        ShelterPlacementJournal.savePlan(archive, plan);
        var first = receiptAt(plan, 0);
        var second = receiptAt(plan, 1);
        var third = receiptAt(plan, 2);
        ShelterPlacementJournal.PrefixReader neverPrefix = (dimension, cell) -> fail("unexpected prefix read");
        ShelterPlacementJournal.PendingReader neverPending = intent -> fail("unexpected pending read");
        var empty = ShelterPlacementJournal.inspectRecovery(archive, pending, receipt, neverPrefix, neverPending);
        assertEquals(ShelterPlacementJournal.RecoverySequence.EMPTY, empty.sequence());
        assertTrue(empty.prefix().isNone());
        assertTrue(empty.pendingState().isNone());

        ShelterPlacementJournal.save(pending, first.intent());
        var firstRead = ShelterPlacementJournal.inspectRecovery(archive, pending, receipt, neverPrefix, intent -> {
            assertEquals(first.intent(), intent);
            return some(new ShelterPlacementIntent.Observation(intent.beforeBlock(), intent.item(), intent.beforeCount()));
        });
        assertEquals(ShelterPlacementJournal.RecoverySequence.FIRST_INTENT, firstRead.sequence());
        assertEquals(some(UNCHANGED), firstRead.pendingState());
        assertEquals(some(new ShelterPlacementJournal.PrefixCheck(0, ShelterPlacementJournal.PrefixObservation.MATCH)),
                firstRead.prefix());

        ShelterPlacementJournal.remove(pending, first.intent());
        ShelterPlacementJournal.save(pending, second.intent());
        assertEquals(ShelterPlacementJournal.RecoverySequence.CONFLICT,
                ShelterPlacementJournal.inspectRecovery(archive, pending, receipt, neverPrefix, neverPending).sequence());
        ShelterPlacementJournal.saveCheckpoint(receipt, first);
        var seen = new java.util.ArrayList<MaterializedShelter.Cell>();
        var inspected = ShelterPlacementJournal.inspectRecovery(archive, pending, receipt,
                (dimension, cell) -> {
                    assertEquals(plan.dimension(), dimension);
                    seen.add(cell);
                    return ShelterPlacementJournal.PrefixObservation.MATCH;
                }, intent -> {
                    assertEquals(second.intent(), intent);
                    return some(new ShelterPlacementIntent.Observation(intent.desiredBlock(), intent.item(), intent.afterCount()));
                });
        assertEquals(ShelterPlacementJournal.RecoverySequence.PREDECESSOR, inspected.sequence());
        assertEquals(java.util.List.of(plan.requirements().plan().cellAt(0)), seen);
        assertEquals(some(APPLIED), inspected.pendingState());
        assertEquals(ShelterPlacementJournal.RecoveryFinding.APPLIED_WITHOUT_MATCHING_RECEIPT, inspected.finding());
        for (var failure : java.util.List.of(ShelterPlacementJournal.PrefixObservation.CONFLICT,
                ShelterPlacementJournal.PrefixObservation.UNAVAILABLE)) {
            var blocked = ShelterPlacementJournal.inspectRecovery(archive, pending, receipt,
                    (dimension, cell) -> failure, neverPending);
            assertEquals(ShelterPlacementJournal.RecoverySequence.PREDECESSOR, blocked.sequence());
            assertEquals(some(new ShelterPlacementJournal.PrefixCheck(0, failure)), blocked.prefix());
            assertTrue(blocked.pendingState().isNone());
        }
        ShelterPlacementJournal.remove(pending, second.intent());
        ShelterPlacementJournal.save(pending, third.intent());
        assertEquals(ShelterPlacementJournal.RecoverySequence.CONFLICT,
                ShelterPlacementJournal.inspectRecovery(archive, pending, receipt, neverPrefix, neverPending).sequence());
        ShelterPlacementJournal.remove(pending, third.intent());
        ShelterPlacementJournal.save(pending, second.intent());
        ShelterPlacementJournal.advanceCheckpoint(receipt, pending, plan, first, second);
        var matching = ShelterPlacementJournal.inspectRecovery(archive, pending, receipt,
                (dimension, cell) -> ShelterPlacementJournal.PrefixObservation.MATCH, intent -> none());
        assertEquals(ShelterPlacementJournal.RecoverySequence.MATCHING_RECEIPT, matching.sequence());
        assertEquals(some(UNAVAILABLE), matching.pendingState());
        assertEquals(ShelterPlacementJournal.RecoveryFinding.UNAVAILABLE, matching.finding());
        ShelterPlacementJournal.remove(pending, second.intent());
        ShelterPlacementJournal.save(pending, first.intent());
        assertEquals(ShelterPlacementJournal.RecoverySequence.CONFLICT,
                ShelterPlacementJournal.inspectRecovery(archive, pending, receipt, neverPrefix, neverPending).sequence());
        ShelterPlacementJournal.remove(pending, first.intent());
        var receiptOnly = ShelterPlacementJournal.inspectRecovery(archive, pending, receipt,
                (dimension, cell) -> ShelterPlacementJournal.PrefixObservation.MATCH, neverPending);
        assertEquals(ShelterPlacementJournal.RecoverySequence.RECEIPT_ONLY, receiptOnly.sequence());
        assertEquals(some(new ShelterPlacementJournal.PrefixCheck(2, ShelterPlacementJournal.PrefixObservation.MATCH)),
                receiptOnly.prefix());
        assertTrue(receiptOnly.pendingState().isNone());
        assertEquals(second, ShelterPlacementJournal.loadCheckpoint(receipt));
        assertFalse(Files.exists(pending));
    }

    private static ShelterPlacementFiles testFiles(Path pending, Path receipt, ShelterPlacementJournal.SavedPlan plan,
            ShelterPlacementIntent intent, Option<ShelterWorkReservations.AppliedCheckpoint> previous,
            ShelterPlacementFiles.Durability durability) {
        return new ShelterPlacementFiles(pending, receipt, plan, intent, previous, checkpoint -> true, durability);
    }

    @Test
    void placementFilesWriteAndAdvanceOnlyTheExactReceiptWithDurabilityBarrier() throws IOException {
        var plan = archivedPlan();
        var pending = directory.resolve("pending.lrpj");
        var receipt = directory.resolve("applied.lrpc");
        var first = receiptAt(plan, 0);
        var second = receiptAt(plan, 1);
        var confirmations = new java.util.ArrayList<ShelterPlacementDispatch.Request>();
        var durable = ShelterPlacementDispatch.Persistence.DURABLE;
        var uncertain = ShelterPlacementDispatch.Persistence.UNCERTAIN;
        assertThrows(IllegalArgumentException.class, () -> testFiles(pending,
                directory.resolve("other/../pending.lrpj"), plan, first.intent(), none(), confirmations::add));
        var proofCalls = new java.util.ArrayList<ShelterWorkReservations.AppliedCheckpoint>();
        var files = new ShelterPlacementFiles(pending, receipt, plan, first.intent(), none(), applied -> {
            assertSame(first, applied);
            assertFalse(Files.exists(receipt));
            proofCalls.add(applied);
            return true;
        }, request -> {
            if (request instanceof ShelterPlacementDispatch.SaveCheckpoint) {
                assertEquals(first, ShelterPlacementJournal.loadCheckpoint(receipt));
            }
            confirmations.add(request);
        });
        var save = new ShelterPlacementDispatch.SaveIntent(first.intent());
        var checkpoint = new ShelterPlacementDispatch.SaveCheckpoint(first);
        var remove = new ShelterPlacementDispatch.RemoveIntent(first.intent());
        assertEquals(durable, files.write(save));
        assertEquals(first.intent(), ShelterPlacementJournal.load(pending));
        assertEquals(durable, files.write(checkpoint));
        assertEquals(first, ShelterPlacementJournal.loadCheckpoint(receipt));
        assertEquals(durable, files.write(remove));
        assertFalse(Files.exists(pending));
        assertEquals(java.util.List.of(save, checkpoint, remove), confirmations);
        assertEquals(java.util.List.of(first), proofCalls);
        assertEquals(uncertain, files.write(save));
        assertEquals(uncertain, files.write(remove));
        var next = testFiles(pending, receipt, plan, second.intent(), some(first), confirmations::add);
        assertEquals(durable, next.write(new ShelterPlacementDispatch.SaveIntent(second.intent())));
        assertEquals(durable, next.write(new ShelterPlacementDispatch.SaveCheckpoint(second)));
        assertEquals(second, ShelterPlacementJournal.loadCheckpoint(receipt));
        assertEquals(second.intent(), ShelterPlacementJournal.load(pending));
        assertEquals(durable, next.write(new ShelterPlacementDispatch.RemoveIntent(second.intent())));
        assertFalse(Files.exists(pending));
    }

    @Test
    void placementFilesRejectOutOfOrderRequestsAndNeverContinueAfterUncertainty() throws IOException {
        var plan = archivedPlan();
        var pending = directory.resolve("pending.lrpj");
        var receipt = directory.resolve("applied.lrpc");
        var first = receiptAt(plan, 0);
        var second = receiptAt(plan, 1);
        var durable = ShelterPlacementDispatch.Persistence.DURABLE;
        var uncertain = ShelterPlacementDispatch.Persistence.UNCERTAIN;
        var save = new ShelterPlacementDispatch.SaveIntent(first.intent());
        var checkpoint = new ShelterPlacementDispatch.SaveCheckpoint(first);
        var remove = new ShelterPlacementDispatch.RemoveIntent(first.intent());
        ShelterPlacementFiles.Durability never = request -> { throw new AssertionError(); };
        for (var invalid : java.util.List.of(new ShelterPlacementDispatch.SaveIntent(second.intent()), checkpoint, remove)) {
            var files = testFiles(pending, receipt, plan, first.intent(), none(), never);
            assertEquals(uncertain, files.write(invalid));
            assertEquals(uncertain, files.write(save));
            assertFalse(Files.exists(pending));
        }
        for (var invalid : java.util.List.of(save, new ShelterPlacementDispatch.SaveCheckpoint(
                new ShelterWorkReservations.AppliedCheckpoint(first.intent(), new ShelterConstructionOrder.Progress(
                        1, first.progress().totalCells() + 1, ShelterConstructionOrder.Status.READY))))) {
            var files = testFiles(pending, receipt, plan, first.intent(), none(), request -> {});
            assertEquals(durable, files.write(save));
            assertEquals(uncertain, files.write(invalid));
            assertEquals(uncertain, files.write(remove));
            assertEquals(first.intent(), ShelterPlacementJournal.load(pending));
            assertFalse(Files.exists(receipt));
            ShelterPlacementJournal.remove(pending, first.intent()); // explicit fixture reconciliation
        }
        for (int failureStage = 0; failureStage < 3; failureStage++) {
            int failAt = failureStage;
            var count = new java.util.concurrent.atomic.AtomicInteger();
            var files = testFiles(pending, receipt, plan, first.intent(), none(), request -> {
                if (count.getAndIncrement() == failAt) {
                    throw new IOException("fixture durability failure");
                }
            });
            assertEquals(failAt == 0 ? uncertain : durable, files.write(save));
            assertEquals(failAt <= 1 ? uncertain : durable, files.write(checkpoint));
            assertEquals(uncertain, files.write(remove));
            assertEquals(uncertain, files.write(save));
            assertEquals(failAt + 1, count.get());
            assertEquals(failAt < 2, Files.exists(pending));
            assertEquals(failAt > 0, Files.exists(receipt));
            if (Files.exists(pending)) ShelterPlacementJournal.remove(pending, first.intent());
            Files.deleteIfExists(receipt);
        }
        var failure = new IllegalStateException("fixture");
        var exceptional = testFiles(pending, receipt, plan, first.intent(), none(),
                request -> { throw failure; });
        assertSame(failure, assertThrows(IllegalStateException.class, () -> exceptional.write(save)));
        assertEquals(uncertain, exceptional.write(remove));
        ShelterPlacementJournal.remove(pending, first.intent());

        var noEffect = testFiles(pending, receipt, plan, first.intent(), none(), request -> {});
        assertEquals(durable, noEffect.write(save));
        assertEquals(durable, noEffect.write(remove));
        assertFalse(Files.exists(receipt));
        assertFalse(Files.exists(pending));
    }

    @Test
    void placementFilesFailClosedOnGapsAndStaleReceipts() throws IOException {
        var plan = archivedPlan();
        var pending = directory.resolve("pending.lrpj");
        var receipt = directory.resolve("applied.lrpc");
        var first = receiptAt(plan, 0);
        var second = receiptAt(plan, 1);
        var third = receiptAt(plan, 2);
        var uncertain = ShelterPlacementDispatch.Persistence.UNCERTAIN;
        ShelterPlacementFiles.Durability never = request -> { throw new AssertionError(); };
        var gap = testFiles(pending, receipt, plan, second.intent(), none(), never);
        assertEquals(uncertain, gap.write(new ShelterPlacementDispatch.SaveIntent(second.intent())));
        assertFalse(Files.exists(pending));
        ShelterPlacementJournal.saveCheckpoint(receipt, first);
        var stale = testFiles(pending, receipt, plan, second.intent(), none(), never);
        assertEquals(uncertain, stale.write(new ShelterPlacementDispatch.SaveIntent(second.intent())));
        var backwards = testFiles(pending, receipt, plan, first.intent(), some(first), never);
        assertEquals(uncertain, backwards.write(new ShelterPlacementDispatch.SaveIntent(first.intent())));
        var skip = testFiles(pending, receipt, plan, third.intent(), some(first), never);
        assertEquals(uncertain, skip.write(new ShelterPlacementDispatch.SaveIntent(third.intent())));
        var unrelated = new ShelterPlacementJournal.SavedPlan(new UUID(9,9), plan.settlement(), plan.worker(),
                plan.approval(), plan.dimension(), plan.requirements());
        var wrong = testFiles(pending, receipt, unrelated, first.intent(), some(first), never);
        assertEquals(uncertain, wrong.write(new ShelterPlacementDispatch.SaveIntent(first.intent())));
        var wrongTotal = new ShelterWorkReservations.AppliedCheckpoint(first.intent(),
                new ShelterConstructionOrder.Progress(1, first.progress().totalCells() + 1,
                        ShelterConstructionOrder.Status.READY));
        Files.delete(receipt);
        ShelterPlacementJournal.saveCheckpoint(receipt, wrongTotal);
        var invalid = testFiles(pending, receipt, plan, second.intent(), some(wrongTotal), never);
        assertEquals(uncertain, invalid.write(new ShelterPlacementDispatch.SaveIntent(second.intent())));
        assertFalse(Files.exists(pending));
        assertEquals(wrongTotal, ShelterPlacementJournal.loadCheckpoint(receipt));
        // A changed pending record must not be overwritten after durable intent.
        Files.delete(receipt);
        var files = testFiles(pending, receipt, plan, first.intent(), none(), request -> {});
        assertEquals(ShelterPlacementDispatch.Persistence.DURABLE,
                files.write(new ShelterPlacementDispatch.SaveIntent(first.intent())));
        ShelterPlacementJournal.remove(pending, first.intent());
        ShelterPlacementJournal.save(pending, second.intent());
        assertEquals(uncertain, files.write(new ShelterPlacementDispatch.SaveCheckpoint(first)));
        assertEquals(second.intent(), ShelterPlacementJournal.load(pending));
        assertFalse(Files.exists(receipt));
    }

    @Test
    void directoryBarrierRoutesExactRequests() throws IOException {
        var pendingDirectory = Files.createDirectory(directory.resolve("journal"));
        var receiptDirectory = Files.createDirectory(directory.resolve("receipts"));
        var pending = pendingDirectory.resolve("pending.lrpj");
        var receipt = receiptDirectory.resolve("applied.lrpc");
        var plan = archivedPlan();
        var first = receiptAt(plan, 0);
        var forced = new java.util.ArrayList<Path>();
        var durability = new ShelterPlacementDurability(pending, receipt,
                path -> { forced.add(path); return DirectorySync.Outcome.FORCED; });
        var save = new ShelterPlacementDispatch.SaveIntent(first.intent());
        var remove = new ShelterPlacementDispatch.RemoveIntent(first.intent());
        durability.confirm(save);
        durability.confirm(new ShelterPlacementDispatch.SaveCheckpoint(first));
        durability.confirm(remove);
        assertEquals(java.util.List.of(pendingDirectory, receiptDirectory, pendingDirectory), forced);
        assertThrows(NullPointerException.class, () -> durability.confirm(null));
        assertThrows(IllegalArgumentException.class, () -> new ShelterPlacementDurability(directory.getRoot(),
                receipt, path -> DirectorySync.Outcome.FORCED));

        var unsupported = new UnsupportedOperationException("fixture provider refusal");
        var refusing = new ShelterPlacementDurability(pending, receipt,
                path -> { throw unsupported; });
        var refusal = assertThrows(IOException.class, () -> refusing.confirm(save));
        assertSame(unsupported, refusal.getCause());
        assertTrue(refusal.getMessage().contains("unsupported"));

        var failure = new IOException("fixture directory force failure");
        var failing = new ShelterPlacementDurability(pending, receipt, path -> { throw failure; });
        var files = testFiles(pending, receipt, plan, first.intent(), none(), failing);
        assertEquals(ShelterPlacementDispatch.Persistence.UNCERTAIN, files.write(save));
        assertEquals(first.intent(), ShelterPlacementJournal.load(pending));
        assertEquals(ShelterPlacementDispatch.Persistence.UNCERTAIN, files.write(remove));
        assertEquals(first.intent(), ShelterPlacementJournal.load(pending));
    }

    @Test
    void refusedCheckpointProofCannotPublishOrReplaceReceipt() throws IOException {
        var pending = directory.resolve("pending.lrpj");
        var receipt = directory.resolve("applied.lrpc");
        var plan = archivedPlan();
        var first = receiptAt(plan, 0);
        var second = receiptAt(plan, 1);
        var forced = new java.util.ArrayList<Path>();
        var barrier = new ShelterPlacementDurability(pending, receipt,
                path -> { forced.add(path); return DirectorySync.Outcome.FORCED; });
        var empty = new ShelterPlacementFiles(pending, receipt, plan, first.intent(), none(), checkpoint -> false, barrier);
        assertEquals(ShelterPlacementDispatch.Persistence.DURABLE,
                empty.write(new ShelterPlacementDispatch.SaveIntent(first.intent())));
        assertEquals(ShelterPlacementDispatch.Persistence.UNCERTAIN,
                empty.write(new ShelterPlacementDispatch.SaveCheckpoint(first)));
        assertFalse(Files.exists(receipt));
        assertEquals(first.intent(), ShelterPlacementJournal.load(pending));
        assertEquals(ShelterPlacementDispatch.Persistence.UNCERTAIN,
                empty.write(new ShelterPlacementDispatch.RemoveIntent(first.intent())));

        ShelterPlacementJournal.remove(pending, first.intent());
        ShelterPlacementJournal.saveCheckpoint(receipt, first);
        byte[] unchanged = Files.readAllBytes(receipt);
        var resumed = new ShelterPlacementFiles(pending, receipt, plan, second.intent(), some(first), checkpoint -> false, barrier);
        assertEquals(ShelterPlacementDispatch.Persistence.DURABLE,
                resumed.write(new ShelterPlacementDispatch.SaveIntent(second.intent())));
        assertEquals(ShelterPlacementDispatch.Persistence.UNCERTAIN,
                resumed.write(new ShelterPlacementDispatch.SaveCheckpoint(second)));
        assertArrayEquals(unchanged, Files.readAllBytes(receipt));
        assertEquals(second.intent(), ShelterPlacementJournal.load(pending));
        assertEquals(java.util.List.of(directory, directory), forced);
    }

    @Test
    void realDirectoryBarrierNeverAcknowledgesMissingDirectory() throws IOException {
        var pending = directory.resolve("pending.lrpj");
        var missing = directory.resolve("missing/applied.lrpc");
        var first = receiptAt(archivedPlan(), 0);
        var durability = new ShelterPlacementDurability(pending, missing, DirectorySync::forceNio);
        assertThrows(IOException.class, () -> durability.confirm(new ShelterPlacementDispatch.SaveCheckpoint(first)));
        // Directory channels are not portable (notably on Windows). The real
        // barrier may refuse this provider, but never substitutes file forcing.
        try {
            durability.confirm(new ShelterPlacementDispatch.SaveIntent(first.intent()));
        } catch (IOException unsupported) {
            assertFalse(unsupported.getMessage().isEmpty());
        }
    }

    @Test
    void filePortRejectsForeignPredecessorAndPermitsVerifiedClearanceGap() throws IOException {
        var plan = archivedPlan();
        var pending = directory.resolve("pending.lrpj");
        var receipt = directory.resolve("applied.lrpc");
        var durable = ShelterPlacementDispatch.Persistence.DURABLE;
        var uncertain = ShelterPlacementDispatch.Persistence.UNCERTAIN;
        var unrelated = new ShelterPlacementJournal.SavedPlan(new UUID(9,9), plan.settlement(), plan.worker(),
                plan.approval(), plan.dimension(), plan.requirements());
        var foreign = receiptAt(unrelated, 0);
        var second = receiptAt(plan, 1);
        ShelterPlacementJournal.saveCheckpoint(receipt, foreign);
        var rejected = testFiles(pending, receipt, plan, second.intent(), some(foreign),
                request -> { throw new AssertionError(); });
        assertEquals(uncertain, rejected.write(new ShelterPlacementDispatch.SaveIntent(second.intent())));
        assertEquals(foreign, ShelterPlacementJournal.loadCheckpoint(receipt));
        assertFalse(Files.exists(pending));
        Files.delete(receipt);

        var req = plan.requirements();
        int before = 0;
        int after = 1;
        while (after < req.plan().cellCount()) {
            if (req.costAt(after).isSome()) {
                if (after > before + 1) break;
                before = after;
            }
            after++;
        }
        assertTrue(after < req.plan().cellCount());
        assertTrue(after > before + 1);
        var first = receiptAt(plan, before);
        var next = receiptAt(plan, after);
        ShelterPlacementJournal.saveCheckpoint(receipt, first);
        var files = testFiles(pending, receipt, plan, next.intent(), some(first), request -> {});
        assertEquals(durable, files.write(new ShelterPlacementDispatch.SaveIntent(next.intent())));
        assertEquals(durable, files.write(new ShelterPlacementDispatch.SaveCheckpoint(next)));
        assertEquals(durable, files.write(new ShelterPlacementDispatch.RemoveIntent(next.intent())));
        assertEquals(next, ShelterPlacementJournal.loadCheckpoint(receipt));
        assertFalse(Files.exists(pending));
    }

    @Test
    void filePortRetainsPendingIntentWhenAcknowledgedReceiptIsLostOrChanged() throws IOException {
        var plan = archivedPlan();
        var pending = directory.resolve("pending.lrpj");
        var receipt = directory.resolve("applied.lrpc");
        var first = receiptAt(plan, 0);
        var second = receiptAt(plan, 1);
        var durable = ShelterPlacementDispatch.Persistence.DURABLE;
        var uncertain = ShelterPlacementDispatch.Persistence.UNCERTAIN;
        for (int damage = 0; damage < 3; damage++) {
            var confirmations = new java.util.concurrent.atomic.AtomicInteger();
            var files = testFiles(pending, receipt, plan, first.intent(), none(),
                    request -> confirmations.incrementAndGet());
            assertEquals(durable, files.write(new ShelterPlacementDispatch.SaveIntent(first.intent())));
            assertEquals(durable, files.write(new ShelterPlacementDispatch.SaveCheckpoint(first)));
            Files.delete(receipt);
            if (damage == 1) {
                ShelterPlacementJournal.saveCheckpoint(receipt, second);
            } else if (damage == 2) {
                Files.write(receipt, new byte[0]);
            }
            var remove = new ShelterPlacementDispatch.RemoveIntent(first.intent());
            assertEquals(uncertain, files.write(remove));
            assertEquals(first.intent(), ShelterPlacementJournal.load(pending));
            assertEquals(2, confirmations.get());
            assertEquals(uncertain, files.write(remove));
            ShelterPlacementJournal.remove(pending, first.intent()); // fixture-only reconciliation
            Files.deleteIfExists(receipt);
        }
        // An aborted next placement must retain exactly the previous durable receipt.
        ShelterPlacementJournal.saveCheckpoint(receipt, first);
        var abort = testFiles(pending, receipt, plan, second.intent(), some(first), request -> {});
        assertEquals(durable, abort.write(new ShelterPlacementDispatch.SaveIntent(second.intent())));
        assertEquals(durable, abort.write(new ShelterPlacementDispatch.RemoveIntent(second.intent())));
        assertEquals(first, ShelterPlacementJournal.loadCheckpoint(receipt));
        assertFalse(Files.exists(pending));

        var changed = testFiles(pending, receipt, plan, second.intent(), some(first), request -> {});
        assertEquals(durable, changed.write(new ShelterPlacementDispatch.SaveIntent(second.intent())));
        Files.delete(receipt);
        assertEquals(uncertain, changed.write(new ShelterPlacementDispatch.RemoveIntent(second.intent())));
        assertEquals(second.intent(), ShelterPlacementJournal.load(pending));
    }

    @Test
    void receiptAdvancementRequiresExactPreviousAndPendingWithoutSkippingPaidCells() throws IOException {
        var plan = archivedPlan();
        var path = directory.resolve("applied.lrpc");
        var pending = directory.resolve("pending.lrpj");
        var first = receiptAt(plan, 0);
        var second = receiptAt(plan, 1);
        var third = receiptAt(plan, 2);
        ShelterPlacementJournal.saveCheckpoint(path, first);
        byte[] intact = Files.readAllBytes(path);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.advanceCheckpoint(path, pending, plan, first, second));
        ShelterPlacementJournal.save(pending, third.intent());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.advanceCheckpoint(path, pending, plan, first, third));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.advanceCheckpoint(path, pending, plan, first, second));
        ShelterPlacementJournal.remove(pending, third.intent());
        ShelterPlacementJournal.save(pending, second.intent());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.advanceCheckpoint(path, pending, plan, second, first));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.advanceCheckpoint(path, pending, plan, first, first));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.advanceCheckpoint(path, pending, plan, second, third));
        var unrelated = new ShelterPlacementJournal.SavedPlan(new UUID(9,9), plan.settlement(), plan.worker(),
                plan.approval(), plan.dimension(), plan.requirements());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.advanceCheckpoint(path, pending, unrelated, first, second));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.advanceCheckpoint(path, pending, plan,
                first, receiptAt(unrelated, 1)));
        int total = plan.requirements().plan().cellCount();
        var wrongTotal = new ShelterWorkReservations.AppliedCheckpoint(first.intent(),
                new ShelterConstructionOrder.Progress(1, total + 1, ShelterConstructionOrder.Status.READY));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.advanceCheckpoint(path, pending, plan, wrongTotal, second));
        var wrongNext = new ShelterWorkReservations.AppliedCheckpoint(second.intent(),
                new ShelterConstructionOrder.Progress(2, total + 1, ShelterConstructionOrder.Status.READY));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.advanceCheckpoint(path, pending, plan, first, wrongNext));
        assertArrayEquals(intact, Files.readAllBytes(path));
        assertEquals(second.intent(), ShelterPlacementJournal.load(pending));

        ShelterPlacementJournal.advanceCheckpoint(path, pending, plan, first, second);
        assertEquals(second, ShelterPlacementJournal.loadCheckpoint(path));
        assertEquals(second.intent(), ShelterPlacementJournal.load(pending));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.advanceCheckpoint(path, pending, plan, first, second));
        ShelterPlacementJournal.remove(pending, second.intent());
        ShelterPlacementJournal.save(pending, third.intent());
        ShelterPlacementJournal.advanceCheckpoint(path, pending, plan, second, third);
        assertEquals(third, ShelterPlacementJournal.loadCheckpoint(path));
        assertEquals(third.intent(), ShelterPlacementJournal.load(pending));
    }

    @Test
    void receiptAdvancementCanCrossVerifiedClearanceButNotAnotherPaidCell() throws IOException {
        var plan = archivedPlan();
        var req = plan.requirements();
        int previous = 0;
        int next = 1;
        // Locate two consecutive paid cells separated by clearance.
        while (next < req.plan().cellCount()) {
            if (req.costAt(next).isSome()) {
                if (next > previous + 1) {
                    break;
                }
                previous = next;
            }
            next++;
        }
        assertTrue(next < req.plan().cellCount());
        assertTrue(next > previous + 1);
        var before = receiptAt(plan, previous);
        var after = receiptAt(plan, next);
        var path = directory.resolve("applied.lrpc");
        var pending = directory.resolve("pending.lrpj");
        ShelterPlacementJournal.saveCheckpoint(path, before);
        ShelterPlacementJournal.save(pending, after.intent());
        var archive = directory.resolve("approved.lrps");
        ShelterPlacementJournal.savePlan(archive, plan);
        var visited = new java.util.ArrayList<MaterializedShelter.Cell>();
        var inspected = ShelterPlacementJournal.inspectRecovery(archive, pending, path, (dimension, cell) -> {
            visited.add(cell);
            return ShelterPlacementJournal.PrefixObservation.MATCH;
        }, intent -> {
            assertEquals(after.intent(), intent);
            return some(new ShelterPlacementIntent.Observation(intent.desiredBlock(), intent.item(), intent.afterCount()));
        });
        assertEquals(ShelterPlacementJournal.RecoverySequence.PREDECESSOR, inspected.sequence());
        assertEquals(ShelterPlacementJournal.RecoveryFinding.APPLIED_WITHOUT_MATCHING_RECEIPT, inspected.finding());
        assertEquals(next, visited.size());
        for (int i = 0; i < next; i++) {
            assertEquals(req.plan().cellAt(i), visited.get(i));
        }
        assertTrue(visited.subList(previous + 1, next).stream().allMatch(cell -> cell.block().isNone()));
        ShelterPlacementJournal.advanceCheckpoint(path, pending, plan, before, after);
        assertEquals(after, ShelterPlacementJournal.loadCheckpoint(path));
        assertEquals(after.intent(), ShelterPlacementJournal.load(pending));
    }

    @Test
    void approvedPlanArchivePreservesGeometryPalettesAndFrozenCosts() throws IOException {
        var saved = archivedPlan();
        var path = directory.resolve("approved.lrps");
        ShelterPlacementJournal.savePlan(path, saved);
        var restored = ShelterPlacementJournal.loadPlan(path);
        assertEquals(saved.order(), restored.order());
        assertEquals(saved.settlement(), restored.settlement());
        assertEquals(saved.worker(), restored.worker());
        assertEquals(saved.approval(), restored.approval());
        assertEquals(saved.dimension(), restored.dimension());
        var original = saved.requirements();
        var decoded = restored.requirements();
        assertEquals(original.plan().geometry().bounds(), decoded.plan().geometry().bounds());
        assertEquals(original.plan().palettes(), decoded.plan().palettes());
        assertEquals(original.demand(), decoded.demand());
        assertEquals(original.plan().cellCount(), decoded.plan().cellCount());
        for (int i = 0; i < original.plan().cellCount(); i++) {
            assertEquals(original.plan().cellAt(i), decoded.plan().cellAt(i));
            assertEquals(original.costAt(i), decoded.costAt(i));
        }
        byte[] intact = Files.readAllBytes(path);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.savePlan(path, saved));
        assertArrayEquals(intact, Files.readAllBytes(path));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.load(path));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadCheckpoint(path));
        var copy = directory.resolve("copy.lrps");
        ShelterPlacementJournal.savePlan(copy, restored);
        assertArrayEquals(intact, Files.readAllBytes(copy));
        assertThrows(IllegalArgumentException.class, () -> new ShelterPlacementJournal.SavedPlan(
                saved.order(), saved.settlement(), saved.worker(), saved.approval(),
                new NamespacedId("a".repeat(257), "b"), original));
    }

    @Test
    void archivedPlanOnlyMatchesItsExactCellAndFrozenItemCost() throws IOException {
        var path = directory.resolve("approved.lrps");
        ShelterPlacementJournal.savePlan(path, archivedPlan());
        var saved = ShelterPlacementJournal.loadPlan(path);
        var req = saved.requirements();
        var cell = req.plan().cellAt(0);
        var cost = req.costAt(0).toOptional().orElseThrow();
        var exact = new ShelterPlacementIntent(saved.order(), saved.settlement(), saved.worker(), saved.approval(),
                0, saved.dimension(), cell.point(), AIR, cell.block().toOptional().orElseThrow(),
                SOURCE, 3, cost.item(), 5, cost.itemsPerCell());
        assertTrue(saved.matches(exact));
        assertFalse(saved.matches(valid()));
        assertFalse(saved.matches(new ShelterPlacementIntent(saved.order(), saved.settlement(), saved.worker(),
                saved.approval(), req.plan().cellCount(), saved.dimension(), cell.point(), AIR,
                exact.desiredBlock(), SOURCE, 3, cost.item(), 5, cost.itemsPerCell())));
        assertFalse(saved.matches(new ShelterPlacementIntent(saved.order(), saved.settlement(), saved.worker(),
                saved.approval(), 0, saved.dimension(), cell.point(), AIR, exact.desiredBlock(),
                SOURCE, 3, cost.item(), 5, 1)));
        assertFalse(saved.matches(new ShelterPlacementIntent(saved.order(), saved.settlement(), saved.worker(),
                saved.approval(), 0, saved.dimension(), cell.point(), AIR, WOOD,
                SOURCE, 3, cost.item(), 5, cost.itemsPerCell())));
        var checkpoint = new ShelterWorkReservations.AppliedCheckpoint(exact,
                new ShelterConstructionOrder.Progress(1, req.plan().cellCount(), ShelterConstructionOrder.Status.READY));
        var budget = new io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget(
                ShelterWorkReservations.MEMORY_BYTES);
        try (var work = ShelterWorkReservations.open(budget,
                io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            int remaining = req.demand().getFirst().count() - cost.itemsPerCell();
            assertEquals(checkpoint.progress(), work.restore(checkpoint, saved,
                    (dimension, expected) -> ShelterPlacementJournal.PrefixObservation.MATCH, item -> some(remaining))
                    .ok().toOptional().orElseThrow());
            assertEquals(remaining, work.reserved(cost.item()));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void startupReadBindsAllRecordsToIndependentApprovedArchive() throws IOException {
        var planPath = directory.resolve("approved.lrps");
        var pendingPath = directory.resolve("pending.lrpj");
        var receiptPath = directory.resolve("applied.lrpc");
        assertThrows(IOException.class, () -> ShelterPlacementJournal.readApprovedRecovery(
                planPath, pendingPath, receiptPath));
        var saved = archivedPlan();
        ShelterPlacementJournal.savePlan(planPath, saved);
        var empty = ShelterPlacementJournal.readApprovedRecovery(planPath, pendingPath, receiptPath);
        assertEquals(saved.order(), empty.plan().order());
        assertEquals(saved.requirements().demand(), empty.plan().requirements().demand());
        assertEquals(ShelterPlacementJournal.RecoveryAssessment.NO_RECORDS, empty.evidence().assess(none()));
        var req = saved.requirements();
        var cell = req.plan().cellAt(0);
        var cost = req.costAt(0).toOptional().orElseThrow();
        var exact = new ShelterPlacementIntent(saved.order(), saved.settlement(), saved.worker(), saved.approval(),
                0, saved.dimension(), cell.point(), AIR, cell.block().toOptional().orElseThrow(),
                SOURCE, 3, cost.item(), 5, cost.itemsPerCell());
        int total = req.plan().cellCount();
        var checkpoint = new ShelterWorkReservations.AppliedCheckpoint(exact,
                new ShelterConstructionOrder.Progress(1, total, ShelterConstructionOrder.Status.READY));
        ShelterPlacementJournal.saveCheckpoint(receiptPath, checkpoint);
        var orphan = ShelterPlacementJournal.readApprovedRecovery(planPath, pendingPath, receiptPath);
        assertEquals(checkpoint, orphan.evidence().receipt().toOptional().orElseThrow());
        assertEquals(ShelterPlacementJournal.RecoveryAssessment.ORPHAN_RECEIPT, orphan.evidence().assess(none()));

        ShelterPlacementJournal.save(pendingPath, valid());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.readApprovedRecovery(
                planPath, pendingPath, receiptPath));
        assertEquals(valid(), ShelterPlacementJournal.load(pendingPath));
        ShelterPlacementJournal.remove(pendingPath, valid());
        ShelterPlacementJournal.save(pendingPath, exact);
        var applied = some(new ShelterPlacementIntent.Observation(exact.desiredBlock(), cost.item(), exact.afterCount()));
        var matched = ShelterPlacementJournal.readApprovedRecovery(planPath, pendingPath, receiptPath);
        assertEquals(ShelterPlacementJournal.RecoveryAssessment.APPLIED_MATCHING_RECEIPT,
                matched.evidence().assess(applied));

        Files.delete(receiptPath);
        var wrongTotal = new ShelterWorkReservations.AppliedCheckpoint(exact,
                new ShelterConstructionOrder.Progress(1, total + 1, ShelterConstructionOrder.Status.READY));
        ShelterPlacementJournal.saveCheckpoint(receiptPath, wrongTotal);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.readApprovedRecovery(
                planPath, pendingPath, receiptPath));
        assertEquals(wrongTotal, ShelterPlacementJournal.loadCheckpoint(receiptPath));

        Files.delete(receiptPath);
        var other = new ShelterWorkReservations.AppliedCheckpoint(valid(),
                new ShelterConstructionOrder.Progress(1, total, ShelterConstructionOrder.Status.READY));
        ShelterPlacementJournal.saveCheckpoint(receiptPath, other);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.readApprovedRecovery(
                planPath, pendingPath, receiptPath));
        assertEquals(other, ShelterPlacementJournal.loadCheckpoint(receiptPath));

        Files.delete(receiptPath);
        var next = req.plan().cellAt(1);
        var nextCost = req.costAt(1).toOptional().orElseThrow();
        var differentStep = new ShelterPlacementIntent(saved.order(), saved.settlement(), saved.worker(),
                saved.approval(), 1, saved.dimension(), next.point(), AIR, next.block().toOptional().orElseThrow(),
                SOURCE, 3, nextCost.item(), 5, nextCost.itemsPerCell());
        ShelterPlacementJournal.saveCheckpoint(receiptPath, new ShelterWorkReservations.AppliedCheckpoint(
                differentStep, new ShelterConstructionOrder.Progress(2, total, ShelterConstructionOrder.Status.READY)));
        assertEquals(ShelterPlacementJournal.RecoveryAssessment.DIFFERENT_INTENT,
                ShelterPlacementJournal.readApprovedRecovery(planPath, pendingPath, receiptPath).evidence().assess(applied));
        assertEquals(exact, ShelterPlacementJournal.load(pendingPath));
    }

    @Test
    void prefixVerificationChecksExactOrderedCellsAndStopsAtFirstConflictOrUnavailable() throws IOException {
        var path = directory.resolve("approved.lrps");
        ShelterPlacementJournal.savePlan(path, archivedPlan());
        var saved = ShelterPlacementJournal.loadPlan(path);
        var plan = saved.requirements().plan();
        var match = ShelterPlacementJournal.PrefixObservation.MATCH;
        int count = plan.cellCount();
        ShelterPlacementJournal.PrefixReader never = (dimension, cell) -> { throw new AssertionError(); };
        assertEquals(new ShelterPlacementJournal.PrefixCheck(0, match),
                ShelterPlacementJournal.verifyPrefix(saved, 0, never));
        assertThrows(IllegalArgumentException.class, () -> ShelterPlacementJournal.verifyPrefix(saved, -1, never));
        assertThrows(IllegalArgumentException.class, () -> ShelterPlacementJournal.verifyPrefix(saved, count + 1, never));

        for (int limit : new int[]{1, count - 1, count}) {
            var cursor = new java.util.concurrent.atomic.AtomicInteger();
            assertEquals(new ShelterPlacementJournal.PrefixCheck(limit, match),
                    ShelterPlacementJournal.verifyPrefix(saved, limit, (dimension, cell) -> {
                        assertEquals(saved.dimension(), dimension);
                        assertEquals(plan.cellAt(cursor.getAndIncrement()), cell);
                        return match;
                    }));
            assertEquals(limit, cursor.get());
        }
        // Cover both structural and clearance cells, including the final one.
        int clearance = java.util.stream.IntStream.range(0, count)
                .filter(i -> plan.cellAt(i).block().isNone()).findFirst().orElseThrow();
        for (var failure : java.util.List.of(ShelterPlacementJournal.PrefixObservation.CONFLICT,
                ShelterPlacementJournal.PrefixObservation.UNAVAILABLE)) {
            for (int stop : new int[]{0, clearance, count - 1}) {
                var cursor = new java.util.concurrent.atomic.AtomicInteger();
                assertEquals(new ShelterPlacementJournal.PrefixCheck(stop, failure),
                        ShelterPlacementJournal.verifyPrefix(saved, count, (dimension, cell) -> {
                            int i = cursor.getAndIncrement();
                            assertEquals(plan.cellAt(i), cell);
                            return i == stop ? failure : match;
                        }));
                assertEquals(stop + 1, cursor.get());
            }
        }
    }

    @Test
    void startupAdmissionRequiresClearedJournalAndVerifiedPrefixBeforeReclaimingStock() throws IOException {
        var planPath = directory.resolve("approved.lrps");
        var pendingPath = directory.resolve("pending.lrpj");
        var receiptPath = directory.resolve("applied.lrpc");
        var saved = archivedPlan();
        ShelterPlacementJournal.savePlan(planPath, saved);
        var req = saved.requirements();
        var cell = req.plan().cellAt(0);
        var cost = req.costAt(0).toOptional().orElseThrow();
        var intent = new ShelterPlacementIntent(saved.order(), saved.settlement(), saved.worker(), saved.approval(),
                0, saved.dimension(), cell.point(), AIR, cell.block().toOptional().orElseThrow(),
                SOURCE, 3, cost.item(), 5, cost.itemsPerCell());
        var checkpoint = new ShelterWorkReservations.AppliedCheckpoint(intent,
                new ShelterConstructionOrder.Progress(1, req.plan().cellCount(), ShelterConstructionOrder.Status.READY));
        var budget = new io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget(
                ShelterWorkReservations.MEMORY_BYTES);
        ShelterPlacementJournal.PrefixReader neverRead = (dimension, expected) -> { throw new AssertionError(); };
        PlacementMaterialAvailability.Reader neverStock = item -> { throw new AssertionError(); };
        try (var work = ShelterWorkReservations.open(budget,
                io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var empty = ShelterPlacementJournal.readApprovedRecovery(planPath, pendingPath, receiptPath);
            assertTrue(work.resumeCleared(empty, neverRead, neverStock)
                    .isErrAnd(ShelterWorkReservations.Admission.MISSING_CHECKPOINT::equals));
            ShelterPlacementJournal.save(pendingPath, intent);
            var pending = ShelterPlacementJournal.readApprovedRecovery(planPath, pendingPath, receiptPath);
            assertTrue(work.resumeCleared(pending, neverRead, neverStock)
                    .isErrAnd(ShelterWorkReservations.Admission.UNRESOLVED_JOURNAL::equals));
            ShelterPlacementJournal.saveCheckpoint(receiptPath, checkpoint);
            var matching = ShelterPlacementJournal.readApprovedRecovery(planPath, pendingPath, receiptPath);
            assertTrue(work.resumeCleared(matching, neverRead, neverStock)
                    .isErrAnd(ShelterWorkReservations.Admission.UNRESOLVED_JOURNAL::equals));
            assertEquals(0, work.reserved(cost.item()));
            assertTrue(work.progress(saved.order()).isNone());
            // Test host simulates independent reconciliation and removal; the
            // resume entry point itself never deletes any file.
            ShelterPlacementJournal.remove(pendingPath, intent);
            var cleared = ShelterPlacementJournal.readApprovedRecovery(planPath, pendingPath, receiptPath);
            var conflict = ShelterPlacementJournal.PrefixObservation.CONFLICT;
            assertTrue(work.resumeCleared(cleared, (dimension, expected) -> conflict, neverStock)
                    .isErrAnd(failure -> failure.equals(new ShelterWorkReservations.PrefixRejected(
                            new ShelterPlacementJournal.PrefixCheck(0, conflict)))));
            assertEquals(0, work.reserved(cost.item()));
            int remaining = req.demand().getFirst().count() - cost.itemsPerCell();
            assertEquals(checkpoint.progress(), work.resumeCleared(cleared, (dimension, expected) -> {
                assertEquals(saved.dimension(), dimension);
                assertEquals(cell, expected);
                return ShelterPlacementJournal.PrefixObservation.MATCH;
            }, item -> {
                assertEquals(cost.item(), item);
                return some(remaining);
            }).ok().toOptional().orElseThrow());
            assertEquals(remaining, work.reserved(cost.item()));
            assertEquals(1, work.preview(saved.order(), saved.worker(), saved.approval(), req.plan().cellAt(1).point())
                    .ok().toOptional().orElseThrow().step().index());
            assertEquals(checkpoint, ShelterPlacementJournal.loadCheckpoint(receiptPath));
            assertFalse(Files.exists(pendingPath));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void approvedPlanArchiveRejectsInvalidGeometryAllocationAndCosts() throws IOException {
        var saved = archivedPlan();
        var path = directory.resolve("approved.lrps");
        ShelterPlacementJournal.savePlan(path, saved);
        byte[] good = Files.readAllBytes(path);
        // Header, three UUIDs, revision, then ASCII modified-UTF dimension.
        int originOffset = 2 * Integer.BYTES + 7 * Long.BYTES + Short.BYTES + WORLD.toString().length();
        int widthOffset = originOffset + 3 * Integer.BYTES;
        int paletteOffset = widthOffset + 3 * Integer.BYTES;
        int blockOffset = paletteOffset + Integer.BYTES;
        int countOffset = blockOffset + Short.BYTES + STONE.toString().length();
        int nextBlockOffset = countOffset + Integer.BYTES;
        for (int[] change : new int[][]{
                {widthOffset, 0}, {originOffset, Integer.MAX_VALUE},
                {paletteOffset, 0}, {paletteOffset, ConstructionPalette.MAX_VARIANTS + 1},
                {countOffset, 0}, {countOffset, 43}, {countOffset, 31},
                {good.length - 2 * Integer.BYTES, 0}}) {
            byte[] bad = good.clone();
            ByteBuffer.wrap(bad).putInt(change[0], change[1]);
            Files.write(path, seal(bad));
            assertThrows(IOException.class, () -> ShelterPlacementJournal.loadPlan(path));
        }
        byte[] duplicate = good.clone();
        System.arraycopy(good, blockOffset, duplicate, nextBlockOffset, Short.BYTES + STONE.toString().length());
        Files.write(path, seal(duplicate));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadPlan(path));
        // Replace the first identifier with valid but excessively long metadata.
        var oversized = new java.io.ByteArrayOutputStream();
        oversized.write(good, 0, blockOffset);
        new java.io.DataOutputStream(oversized).writeUTF("minecraft:" + "a".repeat(257));
        oversized.write(good, countOffset, good.length - countOffset);
        Files.write(path, seal(oversized.toByteArray()));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadPlan(path));
        Files.write(path, new byte[ShelterPlacementJournal.MAX_PLAN_BYTES + 1]);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadPlan(path));
        Files.write(path, good);
        assertEquals(saved.requirements().demand(), ShelterPlacementJournal.loadPlan(path).requirements().demand());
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

    @Test
    void detachedRecoveryRejectsForeignIntentAndForgedReceiptBeforeAnyObservation() throws IOException {
        var plan = archivedPlan();
        var first = receiptAt(plan, 0);
        var second = receiptAt(plan, 1);
        int total = plan.requirements().plan().cellCount();
        var foreign = new ShelterPlacementJournal.SavedPlan(new UUID(90, 1), plan.settlement(),
                plan.worker(), plan.approval(), plan.dimension(), plan.requirements());
        var wrong = receiptAt(foreign, 0);
        ShelterPlacementJournal.PrefixReader noPrefix = (dimension, cell) -> fail("unvalidated prefix");
        ShelterPlacementJournal.PendingReader noPending = intent -> fail("unvalidated intent");
        var badIntents = java.util.List.of(wrong.intent(), new ShelterPlacementIntent(
                plan.order(), plan.settlement(), plan.worker(), plan.approval(), total,
                plan.dimension(), first.intent().target(), AIR, first.intent().desiredBlock(),
                SOURCE, 3, first.intent().item(), 5, first.intent().cost()));
        for (var bad : badIntents) {
            var evidence = new ShelterPlacementJournal.RecoveryEvidence(some(bad), none());
            assertThrows(IOException.class, () -> ShelterPlacementJournal.inspectRecovery(
                    new ShelterPlacementJournal.ApprovedRecovery(plan, evidence), noPrefix, noPending));
        }
        var invalid = java.util.List.of(wrong,
                new ShelterWorkReservations.AppliedCheckpoint(first.intent(),
                        new ShelterConstructionOrder.Progress(2, total, ShelterConstructionOrder.Status.READY)),
                new ShelterWorkReservations.AppliedCheckpoint(first.intent(),
                        new ShelterConstructionOrder.Progress(1, total + 1, ShelterConstructionOrder.Status.READY)),
                new ShelterWorkReservations.AppliedCheckpoint(first.intent(),
                        new ShelterConstructionOrder.Progress(1, total, ShelterConstructionOrder.Status.COMPLETE)),
                new ShelterWorkReservations.AppliedCheckpoint(first.intent(),
                        new ShelterConstructionOrder.Progress(-1, total, ShelterConstructionOrder.Status.READY)));
        for (var receipt : invalid) {
            for (Option<ShelterPlacementIntent> pending : java.util.List.of(
                    io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.<ShelterPlacementIntent>none(),
                    some(first.intent()), some(second.intent()))) {
                var evidence = new ShelterPlacementJournal.RecoveryEvidence(pending, some(receipt));
                assertThrows(IOException.class, () -> ShelterPlacementJournal.inspectRecovery(
                        new ShelterPlacementJournal.ApprovedRecovery(plan, evidence), noPrefix, noPending));
            }
        }
        var seen = new java.util.ArrayList<MaterializedShelter.Cell>();
        var evidence = new ShelterPlacementJournal.RecoveryEvidence(some(second.intent()), some(first));
        var result = ShelterPlacementJournal.inspectRecovery(
                new ShelterPlacementJournal.ApprovedRecovery(plan, evidence), (dimension, cell) -> {
                    assertEquals(plan.dimension(), dimension);
                    seen.add(cell);
                    return ShelterPlacementJournal.PrefixObservation.MATCH;
                }, intent -> {
                    assertEquals(second.intent(), intent);
                    return some(new ShelterPlacementIntent.Observation(
                            intent.beforeBlock(), intent.item(), intent.beforeCount()));
                });
        assertEquals(java.util.List.of(plan.requirements().plan().cellAt(0)), seen);
        assertEquals(ShelterPlacementJournal.RecoveryFinding.PENDING_UNCHANGED, result.finding());
    }

    @Test
    void checkpointProofCannotAuthorizeChangedPendingOrReceipt() throws IOException {
        var plan = archivedPlan();
        var first = receiptAt(plan, 0);
        var second = receiptAt(plan, 1);
        var pending = directory.resolve("pending.lrpj");
        var receipt = directory.resolve("applied.lrpc");
        var durable = ShelterPlacementDispatch.Persistence.DURABLE;
        var uncertain = ShelterPlacementDispatch.Persistence.UNCERTAIN;
        for (boolean changePending : new boolean[]{true, false}) {
            var files = new ShelterPlacementFiles(pending, receipt, plan, first.intent(), none(), proof -> {
                try {
                    if (changePending) {
                        ShelterPlacementJournal.remove(pending, first.intent());
                        ShelterPlacementJournal.save(pending, second.intent());
                    } else {
                        ShelterPlacementJournal.saveCheckpoint(receipt, second);
                    }
                } catch (IOException failure) {
                    throw new java.io.UncheckedIOException(failure);
                }
                return true;
            }, request -> {});
            assertEquals(durable, files.write(new ShelterPlacementDispatch.SaveIntent(first.intent())));
            assertEquals(uncertain, files.write(new ShelterPlacementDispatch.SaveCheckpoint(first)));
            assertEquals(uncertain, files.write(new ShelterPlacementDispatch.RemoveIntent(first.intent())));
            assertEquals(changePending ? second.intent() : first.intent(), ShelterPlacementJournal.load(pending));
            if (changePending) assertFalse(Files.exists(receipt));
            else assertEquals(second, ShelterPlacementJournal.loadCheckpoint(receipt));
            Files.delete(pending);
            Files.deleteIfExists(receipt);
        }
    }

    @Test
    void everyDurabilityAcknowledgementRequiresExactRecordReadback() throws IOException {
        var plan = archivedPlan();
        var first = receiptAt(plan, 0);
        var second = receiptAt(plan, 1);
        var durable = ShelterPlacementDispatch.Persistence.DURABLE;
        var uncertain = ShelterPlacementDispatch.Persistence.UNCERTAIN;
        var requests = java.util.List.of(new ShelterPlacementDispatch.SaveIntent(first.intent()),
                new ShelterPlacementDispatch.SaveCheckpoint(first),
                new ShelterPlacementDispatch.RemoveIntent(first.intent()));
        for (int failureStage = 0; failureStage < requests.size(); failureStage++) {
            var pending = directory.resolve("pending-" + failureStage);
            var receipt = directory.resolve("receipt-" + failureStage);
            var failAt = requests.get(failureStage);
            var barriers = new java.util.ArrayList<ShelterPlacementDispatch.Request>();
            var files = testFiles(pending, receipt, plan, first.intent(), none(), request -> {
                barriers.add(request);
                if (request.equals(failAt)) {
                    switch (request) {
                        case ShelterPlacementDispatch.SaveIntent(var value) -> {
                            ShelterPlacementJournal.remove(pending, value);
                            ShelterPlacementJournal.save(pending, second.intent());
                        }
                        case ShelterPlacementDispatch.SaveCheckpoint(var value) -> Files.delete(receipt);
                        case ShelterPlacementDispatch.RemoveIntent(var value) ->
                                ShelterPlacementJournal.save(pending, second.intent());
                    }
                }
            });
            for (int step = 0; step < requests.size(); step++) {
                assertEquals(step < failureStage ? durable : uncertain, files.write(requests.get(step)));
            }
            assertEquals(requests.subList(0, failureStage + 1), barriers);
            assertEquals(failureStage == 1 ? first.intent() : second.intent(),
                    ShelterPlacementJournal.load(pending));
            if (failureStage == 2) assertEquals(first, ShelterPlacementJournal.loadCheckpoint(receipt));
            else assertFalse(Files.exists(receipt));
            assertEquals(uncertain, files.write(requests.getFirst()));
        }
    }
}
