package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.zip.CRC32C;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class ShelterSavedScheduleTest {
    private static final BlockPoint ORIGIN = new BlockPoint(8, 64, 8);
    private static final BlockPoint REFUGE = new BlockPoint(7, 65, 10);
    private static final Cuboid PLOT = new Cuboid(ORIGIN, new BlockPoint(12, 68, 12));
    private static final Cuboid SITE = new Cuboid(new BlockPoint(6, 63, 6), new BlockPoint(14, 69, 14));
    private static final NamespacedId STONE = new NamespacedId("livingrealms", "stone");
    private static final NamespacedId COBBLE = new NamespacedId("minecraft", "cobblestone");
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    @TempDir Path temp;

    private static ShelterPlacementJournal.SavedPlan approval(long revision, int quantity) {
        return approvalAt(revision, quantity, ORIGIN, COBBLE);
    }

    private static ShelterPlacementJournal.SavedPlan approvalAt(long revision, int quantity,
            BlockPoint origin, NamespacedId block) {
        var plot = new Cuboid(origin, new BlockPoint(origin.x() + 4, origin.y() + 4, origin.z() + 4));
        var shape = ShelterPlan.create(origin, 5, 5, 3, plot).ok().toOptional().orElseThrow();
        var preference = new MaterializedShelter.Preference(STONE, Set.of());
        var model = MaterializedShelter.create(shape, preference, preference, preference,
                List.of(new ConstructionPalette.Candidate(block, STONE, Set.of(
                        new NamespacedId("livingrealms", "construction/floor"),
                        new NamespacedId("livingrealms", "construction/wall"),
                        new NamespacedId("livingrealms", "construction/roof")), 96, true)))
                .ok().toOptional().orElseThrow();
        var requirement = ShelterMaterialRequirements.resolve(model,
                state -> some(new PlacementMaterialDemand.Cost(COBBLE, quantity)), new MemoryBudget(512_000))
                .ok().toOptional().orElseThrow();
        return new ShelterPlacementJournal.SavedPlan(new UUID(1,2), new UUID(3,4), new UUID(5,6),
                new Revision(revision), WORLD, requirement);
    }

    private static ShelterPlacementJournal.SavedSchedule plan(ShelterPlacementJournal.SavedPlan archive) {
        var choices = ShelterBuildSite.plan(archive.requirements().plan(), SITE, REFUGE, 512,
                new MemoryBudget(512_000), COBBLE::equals,
                p -> p.y() == 63 || (p.y() == 64 && !PLOT.contains(p))
                        ? ShelterBuildSite.Sample.SOLID_SUPPORT : ShelterBuildSite.Sample.OPEN)
                .ok().toOptional().orElseThrow();
        return new ShelterPlacementJournal.SavedSchedule(REFUGE, choices);
    }

    @Test
    void selectedRouteCannotSkipAnUnacknowledgedCellOrReinterpretTheOldCursor() throws IOException {
        var archive = approval(7, 1);
        var schedule = plan(archive);
        var path = temp.resolve("route.lrsq");
        var identity = ShelterPlacementJournal.saveSchedule(path, archive, schedule);
        var budget = new MemoryBudget(512_000);
        // Load a separately decoded but structurally identical plan to exercise exact comparison.
        var selected = ShelterSelectedApproach.load(path, approval(7, 1), identity);
        try (var work = ShelterWorkReservations.open(budget,
                io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(selected.next(work, 0, WORLD).isErr());
            assertTrue(work.reserve(archive.order(), archive.settlement(), archive.worker(), archive.approval(), WORLD,
                    archive.requirements(), item -> some(96)).isOk());
            var approach = selected.next(work, 0, WORLD).ok().toOptional().orElseThrow();
            assertEquals(schedule.placements().getFirst().stance(), approach.stance());
            assertEquals(REFUGE, approach.refuge());
            assertEquals(0, approach.target().pending().step().index());
            assertEquals(96, work.reserved(COBBLE));
            assertTrue(selected.next(work, 1, WORLD).isErrAnd(ShelterSelectedApproach.Rejected.STALE_PLAN::equals));
            assertTrue(selected.next(work, 25, WORLD).isErrAnd(ShelterSelectedApproach.Rejected.SEQUENCE_DIVERGES::equals));
            assertTrue(selected.next(work, -1, WORLD).isErrAnd(ShelterSelectedApproach.Rejected.SEQUENCE_DIVERGES::equals));
            assertTrue(selected.next(work, 0, new NamespacedId("minecraft", "the_nether"))
                    .isErrAnd(ShelterSelectedApproach.Rejected.STALE_PLAN::equals));
            assertTrue(work.advance(archive.order(), archive.worker(), archive.approval(), approach.stance(),
                    (step, cost) -> ShelterConstructionOrder.Outcome.COMMITTED).isOk());
            assertTrue(selected.next(work, 0, WORLD).isErrAnd(ShelterSelectedApproach.Rejected.STALE_PLAN::equals));
            assertEquals(1, selected.next(work, 1, WORLD).ok().toOptional().orElseThrow().target().pending().step().index());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void selectedPlacementIdentifiesTheActualPredecessorBeyondTheCanonicalPrefix() throws IOException {
        var archive = approval(7, 1);
        var schedule = plan(archive);
        var path = temp.resolve("selected-placement.lrsq");
        var identity = ShelterPlacementJournal.saveSchedule(path, archive, schedule);
        var selected = ShelterSelectedApproach.load(path, archive, identity);
        assertTrue(selected.scheduledPlacement(-1).isNone());
        assertTrue(selected.scheduledPlacement(schedule.placements().size()).isNone());
        for (int ordinal = 0; ordinal < schedule.placements().size(); ordinal++) {
            var step = selected.scheduledPlacement(ordinal).toOptional().orElseThrow();
            assertEquals(identity, step.sequenceIdentity());
            assertEquals(ordinal, step.ordinal());
            assertEquals(schedule.placements().get(ordinal), step.placement());
            if (ordinal == 0) {
                assertTrue(step.predecessorCellIndex().isNone());
            } else {
                assertEquals(some(schedule.placements().get(ordinal - 1).cellIndex()), step.predecessorCellIndex());
            }
        }
        var divergence = selected.scheduledPlacement(25).toOptional().orElseThrow();
        assertNotEquals(25, divergence.placement().cellIndex());
        assertEquals(some(24), divergence.predecessorCellIndex());
        var next = selected.scheduledPlacement(26).toOptional().orElseThrow();
        assertEquals(some(divergence.placement().cellIndex()), next.predecessorCellIndex());
    }

    @Test
    void selectedCheckpointCrossesRoofBeforeWallAndRejectsLegacyCursors() throws IOException {
        var archive = approval(7, 1);
        var schedule = plan(archive);
        var route = temp.resolve("route.lrsq");
        var selected = ShelterSelectedApproach.load(route, archive,
                ShelterPlacementJournal.saveSchedule(route, archive, schedule));
        var pending = temp.resolve("step.lrpj");
        var receipt = temp.resolve("selected.lrsp");
        var first = checkpoint(archive, selected, 0);
        var second = checkpoint(archive, selected, 1);
        putPending(pending, second.intent());
        assertThrows(IOException.class, () ->
                ShelterPlacementJournal.advanceSelectedCheckpoint(receipt, pending, selected, none(), second));
        assertFalse(Files.exists(receipt));
        assertThrows(IOException.class, () ->
                ShelterPlacementJournal.advanceSelectedCheckpoint(receipt, pending, selected, none(), first));
        Option<ShelterPlacementJournal.SelectedCheckpoint> former = none();
        for (int ordinal = 0; ordinal < schedule.placements().size(); ordinal++) {
            var next = checkpoint(archive, selected, ordinal);
            putPending(pending, next.intent());
            var previous = former;
            if (ordinal > 0) {
                var old = previous.toOptional().orElseThrow();
                assertEquals(old, ShelterPlacementJournal.loadSelectedCheckpoint(receipt, selected));
                assertThrows(IOException.class, () ->
                        ShelterPlacementJournal.advanceSelectedCheckpoint(receipt, pending, selected, previous, old));
            }
            ShelterPlacementJournal.advanceSelectedCheckpoint(receipt, pending, selected, previous, next);
            assertEquals(next.intent(), ShelterPlacementJournal.load(pending));
            assertEquals(next, ShelterPlacementJournal.loadSelectedCheckpoint(receipt, selected));
            former = some(next);
            if (ordinal == 25) {
                assertEquals(ShelterPlan.Role.ROOF,
                        archive.requirements().plan().cellAt(next.intent().cellIndex()).role());
                var canonicalCell = new ShelterPlacementJournal.SelectedCheckpoint(
                        next.sequenceIdentity(), ordinal, placementIntent(archive, 25));
                assertThrows(IOException.class, () ->
                        ShelterPlacementJournal.advanceSelectedCheckpoint(receipt, pending, selected, previous, canonicalCell));
                var skipped = checkpoint(archive, selected, ordinal + 1);
                putPending(pending, skipped.intent());
                assertThrows(IOException.class, () ->
                        ShelterPlacementJournal.advanceSelectedCheckpoint(receipt, pending, selected, previous, skipped));
                var foreign = new ShelterPlacementJournal.SelectedCheckpoint(
                        "0".repeat(64), ordinal, next.intent());
                assertThrows(IOException.class, () ->
                        ShelterPlacementJournal.advanceSelectedCheckpoint(receipt, pending, selected, previous, foreign));
                assertThrows(IOException.class, () -> ShelterPlacementJournal.loadCheckpoint(receipt));
                assertThrows(IOException.class, () -> ShelterPlacementJournal.loadSelectedCheckpoint(pending, selected));
                assertEquals(next, ShelterPlacementJournal.loadSelectedCheckpoint(receipt, selected));
            }
            if (ordinal == 50) {
                assertTrue(next.intent().cellIndex() < previous.toOptional().orElseThrow().intent().cellIndex());
            }
        }
        var winner = ShelterPlacementJournal.loadSelectedCheckpoint(receipt, selected);
        var reordered = new ArrayList<>(schedule.placements());
        Collections.swap(reordered, 1, 2);
        var otherRoute = temp.resolve("other.lrsq");
        var other = ShelterSelectedApproach.load(otherRoute, archive, ShelterPlacementJournal.saveSchedule(
                otherRoute, archive, new ShelterPlacementJournal.SavedSchedule(REFUGE, reordered)));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadSelectedCheckpoint(receipt, other));
        assertEquals(winner, ShelterPlacementJournal.loadSelectedCheckpoint(receipt, selected));
    }

    private static ShelterPlacementJournal.SelectedCheckpoint checkpoint(ShelterPlacementJournal.SavedPlan archive,
            ShelterSelectedApproach selected, int ordinal) {
        var step = selected.scheduledPlacement(ordinal).toOptional().orElseThrow();
        return new ShelterPlacementJournal.SelectedCheckpoint(
                step.sequenceIdentity(), ordinal, placementIntent(archive, step.placement().cellIndex()));
    }

    private static ShelterPlacementIntent placementIntent(ShelterPlacementJournal.SavedPlan archive, int index) {
        var cell = archive.requirements().plan().cellAt(index);
        var desired = cell.block().toOptional().orElseThrow();
        return new ShelterPlacementIntent(archive.order(), archive.settlement(), archive.worker(), archive.approval(),
                index, WORLD, cell.point(), new NamespacedId("minecraft", "air"), desired,
                new BlockPoint(3, 64, 3), 0, COBBLE, 64, 1);
    }

    private static void putPending(Path pending, ShelterPlacementIntent step) throws IOException {
        Files.deleteIfExists(pending);
        ShelterPlacementJournal.save(pending, step);
    }

    @Test
    void savedPredecessorsAreCheckedInSelectedOrderWithoutReadingTheUnpaidOrCurrentCell() throws IOException {
        var archive = approval(7, 1);
        var schedule = plan(archive);
        var route = temp.resolve("saved-prefix.lrsq");
        var selected = ShelterSelectedApproach.load(route, archive,
                ShelterPlacementJournal.saveSchedule(route, archive, schedule));
        int ordinal = 27; // includes already selected roof placements
        var current = checkpoint(archive, selected, ordinal);
        var seen = new ArrayList<BlockPoint>();
        assertTrue(selected.verifySavedPredecessors(current, (world, cell) -> {
            assertEquals(WORLD, world);
            seen.add(cell.point());
            return ShelterPlacementJournal.PrefixObservation.MATCH;
        }));
        assertEquals(schedule.placements().subList(0, ordinal).stream().map(step ->
                archive.requirements().plan().cellAt(step.cellIndex()).point()).toList(), seen);
        seen.clear();
        assertFalse(selected.verifySavedPredecessors(current, (world, cell) -> {
            seen.add(cell.point());
            return ShelterPlacementJournal.PrefixObservation.UNAVAILABLE;
        }));
        assertEquals(1, seen.size());
        var wrong = new ShelterPlacementJournal.SelectedCheckpoint(current.sequenceIdentity(), ordinal - 1, current.intent());
        assertFalse(selected.verifySavedPredecessors(wrong, (world, cell) -> fail("foreign checkpoint must not access the world")));
        var staleApproval = new ShelterPlacementJournal.SelectedCheckpoint(current.sequenceIdentity(), ordinal,
                placementIntent(approval(8, 1), current.intent().cellIndex()));
        assertFalse(selected.verifySavedPredecessors(staleApproval,
                (world, cell) -> fail("stale approval must not access the world")));
    }

    @Test
    void sameOrderCannotSwapFrozenCostsOrSettlementOnSelectedRoute() throws IOException {
        var archive = approval(7, 1);
        var path = temp.resolve("bound.lrsq");
        var identity = ShelterPlacementJournal.saveSchedule(path, archive, plan(archive));
        var selected = ShelterSelectedApproach.load(path, archive, identity);
        var budget = new MemoryBudget(512_000);
        for (var different : List.of(approval(7, 2),
                approvalAt(7, 1, new BlockPoint(ORIGIN.x() + 1, ORIGIN.y(), ORIGIN.z()), COBBLE),
                approvalAt(7, 1, ORIGIN, new NamespacedId("minecraft", "andesite")))) {
            try (var work = ShelterWorkReservations.open(budget,
                    io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
                assertTrue(work.reserve(archive.order(), archive.settlement(), archive.worker(), archive.approval(), WORLD,
                        different.requirements(), item -> some(192)).isOk());
                assertTrue(selected.next(work, 0, WORLD).isErrAnd(new ShelterSelectedApproach.WorkRejected(
                        ShelterWorkReservations.Admission.STALE_PREVIEW)::equals));
            }
        }
        try (var work = ShelterWorkReservations.open(budget,
                io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.reserve(archive.order(), new UUID(6, 8), archive.worker(), archive.approval(), WORLD,
                    archive.requirements(), item -> some(96)).isOk());
            assertTrue(selected.next(work, 0, WORLD).isErrAnd(ShelterSelectedApproach.Rejected.STALE_PLAN::equals));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void savedScheduleRejectsEmptyOversizedAndNullInputsAndDetachesTheList() {
        var entry = new ShelterBuildPlan.Placement(0, REFUGE);
        assertThrows(IllegalArgumentException.class,
                () -> new ShelterPlacementJournal.SavedSchedule(REFUGE, List.of()));
        int maximum = ShelterPlan.MAX_SIDE * ShelterPlan.MAX_SIDE * (ShelterPlan.MAX_WALL_HEIGHT + 2);
        assertThrows(IllegalArgumentException.class, () -> new ShelterPlacementJournal.SavedSchedule(
                REFUGE, Collections.nCopies(maximum + 1, entry)));
        assertThrows(NullPointerException.class, () -> new ShelterPlacementJournal.SavedSchedule(null, List.of(entry)));
        assertThrows(NullPointerException.class, () -> new ShelterPlacementJournal.SavedSchedule(REFUGE, null));
        var input = new ArrayList<>(List.of(entry));
        var schedule = new ShelterPlacementJournal.SavedSchedule(REFUGE, input);
        input.clear();
        assertEquals(List.of(entry), schedule.placements());
        assertEquals(maximum, new ShelterPlacementJournal.SavedSchedule(
                REFUGE, Collections.nCopies(maximum, entry)).placements().size());
    }

    @Test
    void canonicalPaidOrderDoesNotConvertUnpaidClearanceToPlacement() throws IOException {
        var archive = approval(7, 1);
        var plan = archive.requirements().plan();
        var paid = new ArrayList<ShelterBuildPlan.Placement>();
        for (int index = 0; index < plan.cellCount(); index++) {
            var cell = plan.cellAt(index);
            if (cell.block().isSome()) {
                var point = cell.point();
                paid.add(new ShelterBuildPlan.Placement(index,
                        new BlockPoint(point.x(), point.y() + 1, point.z())));
            }
        }
        var path = temp.resolve("canonical-paid.lrsq");
        var identity = ShelterPlacementJournal.saveSchedule(path, archive,
                new ShelterPlacementJournal.SavedSchedule(REFUGE, paid));
        var selected = ShelterSelectedApproach.load(path, archive, identity);
        var budget = new MemoryBudget(512_000);
        try (var work = ShelterWorkReservations.open(budget,
                io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            // The final paid entry is valid despite interspersed unpaid cells,
            // but still cannot be routed until its live work cursor arrives.
            assertTrue(selected.next(work, paid.size() - 1, WORLD).isErrAnd(new ShelterSelectedApproach.WorkRejected(
                    ShelterWorkReservations.Admission.UNKNOWN_ORDER)::equals));
            assertTrue(selected.next(work, paid.size(), WORLD)
                    .isErrAnd(ShelterSelectedApproach.Rejected.SEQUENCE_DIVERGES::equals));
        }
    }

    @Test
    void reloadsIndependentScheduleWithoutChangingTheLegacyArchiveOrCanonicalCursor() throws IOException {
        var archive = approval(7, 1);
        var schedule = plan(archive);
        var old = temp.resolve("original.lrps");
        var newer = temp.resolve("selected.lrsq");
        ShelterPlacementJournal.savePlan(old, archive);
        byte[] before = Files.readAllBytes(old);
        String selected = ShelterPlacementJournal.saveSchedule(newer, archive, schedule);
        var reloaded = ShelterPlacementJournal.loadPlan(old);
        assertEquals(96, schedule.placements().size());
        assertEquals(schedule, ShelterPlacementJournal.loadSchedule(newer, reloaded, selected));
        assertEquals(ShelterPlan.Role.WALL, reloaded.requirements().plan().cellAt(25).role());
        assertEquals(ShelterPlan.Role.ROOF, reloaded.requirements().plan()
                .cellAt(schedule.placements().get(25).cellIndex()).role());
        assertThrows(UnsupportedOperationException.class, () -> schedule.placements().removeFirst());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveSchedule(newer, reloaded, schedule));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadSchedule(old, reloaded, selected));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadPlan(newer));
        assertArrayEquals(before, Files.readAllBytes(old));
    }

    @Test
    void rejectsOtherApprovalMaterialCostAndAValidButUnselectedOrder() throws IOException {
        var archive = approval(7, 1);
        var schedule = plan(archive);
        var current = temp.resolve("current.lrsq");
        String selected = ShelterPlacementJournal.saveSchedule(current, archive, schedule);
        byte[] intact = Files.readAllBytes(current);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadSchedule(current, approval(8, 1), selected));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadSchedule(current, approval(7, 2), selected));
        var reordered = new ArrayList<>(schedule.placements());
        Collections.swap(reordered, reordered.size() - 3, reordered.size() - 1);
        var replacement = new ShelterPlacementJournal.SavedSchedule(REFUGE, reordered);
        var other = temp.resolve("alternative.lrsq");
        String alternative = ShelterPlacementJournal.saveSchedule(other, archive, replacement);
        assertNotEquals(selected, alternative);
        assertEquals(replacement, ShelterPlacementJournal.loadSchedule(other, archive, alternative));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadSchedule(other, archive, selected));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadSchedule(current, archive, "not a digest"));
        assertArrayEquals(intact, Files.readAllBytes(current));
    }

    @Test
    void acceptsNoPartialDuplicateUnpaidOrObstructedSequence() throws IOException {
        var archive = approval(7, 1);
        var schedule = plan(archive);
        var out = temp.resolve("must-not-exist.lrsq");
        var choices = schedule.placements();
        for (var replacement : List.of(
                choices.get(1),
                new ShelterBuildPlan.Placement(-1, REFUGE),
                new ShelterBuildPlan.Placement(125, REFUGE),
                new ShelterBuildPlan.Placement(31, REFUGE),
                new ShelterBuildPlan.Placement(0, ORIGIN),
                new ShelterBuildPlan.Placement(0, new BlockPoint(8,63,8)),
                new ShelterBuildPlan.Placement(0, new BlockPoint(Integer.MIN_VALUE,65,8)))) {
            var broken = new ArrayList<>(choices);
            broken.set(0, replacement);
            assertThrows(IOException.class, () -> ShelterPlacementJournal.saveSchedule(out, archive,
                    new ShelterPlacementJournal.SavedSchedule(REFUGE, broken)), replacement.toString());
        }
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveSchedule(out, archive,
                new ShelterPlacementJournal.SavedSchedule(REFUGE, choices.subList(1, choices.size()))));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveSchedule(out, archive,
                new ShelterPlacementJournal.SavedSchedule(new BlockPoint(8,63,8), choices)));
        for (var refuge : List.of(ORIGIN, new BlockPoint(7, Integer.MAX_VALUE, 10))) {
            assertThrows(IOException.class, () -> ShelterPlacementJournal.saveSchedule(out, archive,
                    new ShelterPlacementJournal.SavedSchedule(refuge, choices)));
        }
        assertFalse(Files.exists(out));
    }

    @Test
    void rejectsTruncatedLargeOrMismatchedDataEvenWhenAReplacementHasValidCrc() throws IOException {
        var archive = approval(7, 1);
        var path = temp.resolve("selected.lrsq");
        String selected = ShelterPlacementJournal.saveSchedule(path, archive, plan(archive));
        byte[] intact = Files.readAllBytes(path);
        var altered = intact.clone();
        altered[altered.length - 1] ^= 1;
        Files.write(path, altered);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadSchedule(path, archive, selected));
        for (int count : new int[]{0, -1, 1_000_000}) {
            altered = intact.clone();
            ByteBuffer.wrap(altered).putInt(8 + 32 + 12, count);
            var crc = new CRC32C();
            crc.update(altered, 0, altered.length - Integer.BYTES);
            ByteBuffer.wrap(altered).putInt(altered.length - Integer.BYTES, (int) crc.getValue());
            Files.write(path, altered);
            assertThrows(IOException.class, () -> ShelterPlacementJournal.loadSchedule(path, archive, selected));
        }
        Files.write(path, new byte[ShelterPlacementJournal.MAX_SCHEDULE_BYTES + 1]);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadSchedule(path, archive, selected));
    }

    @Test
    void observedPlacementAcceptsOnlyRealSelectedOrdinalsAndCanonicalIdentity() throws IOException {
        var archive = approval(7, 1);
        var schedule = plan(archive);
        String identity = ShelterPlacementJournal.saveSchedule(temp.resolve("selected.lrsq"), archive, schedule);
        int paid = schedule.placements().size();
        int last = schedule.placements().getLast().cellIndex();
        var materialized = archive.requirements().plan();
        assertTrue(paid < materialized.cellCount());
        int unpaid = java.util.stream.IntStream.range(0, materialized.cellCount())
                .filter(index -> materialized.cellAt(index).block().isNone()).findFirst().orElseThrow();

        var invalid = temp.resolve("invalid.lr");
        for (int ordinal : new int[]{-1, paid, materialized.cellCount()}) {
            assertThrows(IOException.class, () -> ShelterPlacementJournal.saveObservedPlacement(
                    invalid, archive, identity, ordinal, last));
        }
        for (int index : new int[]{-1, materialized.cellCount(), unpaid}) {
            assertThrows(IOException.class, () -> ShelterPlacementJournal.saveObservedPlacement(
                    invalid, archive, identity, 0, index));
        }
        for (String invalidIdentity : List.of("0".repeat(63), "g".repeat(64), "A".repeat(64))) {
            assertThrows(IOException.class, () -> ShelterPlacementJournal.saveObservedPlacement(
                    invalid, archive, invalidIdentity, paid - 1, last));
        }
        assertFalse(Files.exists(invalid));

        var observed = temp.resolve("observed.lr");
        ShelterPlacementJournal.saveObservedPlacement(observed, archive, identity, paid - 1, last);
        ShelterPlacementJournal.verifyObservedPlacement(observed, archive, identity, paid - 1, last);
        byte[] original = Files.readAllBytes(observed);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyObservedPlacement(
                observed, archive, identity, paid, last));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyObservedPlacement(
                observed, archive, identity, paid - 2, last));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyObservedPlacement(
                observed, archive, identity, paid - 1, schedule.placements().getFirst().cellIndex()));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyObservedPlacement(
                observed, approval(8, 1), identity, paid - 1, last));
        String otherIdentity = (identity.charAt(0) == '0' ? "1" : "0") + identity.substring(1);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyObservedPlacement(
                observed, archive, otherIdentity, paid - 1, last));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveObservedPlacement(
                observed, archive, identity, paid - 1, last));
        assertArrayEquals(original, Files.readAllBytes(observed));
    }
}
