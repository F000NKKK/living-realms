package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.zip.CRC32C;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterScaffoldOrder.*;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class ShelterScaffoldOrderTest {
    private static final BlockPoint ORIGIN = new BlockPoint(8, 64, 8);
    private static final BlockPoint REFUGE = new BlockPoint(7, 65, 10);
    private static final Cuboid PLOT = new Cuboid(ORIGIN, new BlockPoint(12, 68, 12));
    private static final Cuboid SITE = new Cuboid(new BlockPoint(6, 63, 6), new BlockPoint(14, 69, 14));
    private static final NamespacedId COBBLE = new NamespacedId("minecraft", "cobblestone");
    private static final NamespacedId FAMILY = new NamespacedId("livingrealms", "stone");
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final ShelterBuildSite.SupportAction A =
            new ShelterBuildSite.SupportAction(new BlockPoint(7, 64, 9), REFUGE);
    private static final ShelterBuildSite.SupportAction B =
            new ShelterBuildSite.SupportAction(new BlockPoint(7, 64, 11), REFUGE);

    private static ShelterPlacementJournal.SavedPlan approved() {
        var geometry = ShelterPlan.create(ORIGIN, 5, 5, 3, PLOT).ok().toOptional().orElseThrow();
        var preference = new MaterializedShelter.Preference(FAMILY, Set.of());
        var plan = MaterializedShelter.create(geometry, preference, preference, preference,
                List.of(new ConstructionPalette.Candidate(COBBLE, FAMILY, Set.of(
                        new NamespacedId("livingrealms", "construction/floor"),
                        new NamespacedId("livingrealms", "construction/wall"),
                        new NamespacedId("livingrealms", "construction/roof")), 96, true)))
                .ok().toOptional().orElseThrow();
        var requirements = ShelterMaterialRequirements.resolve(plan,
                state -> some(new PlacementMaterialDemand.Cost(COBBLE, 1)), new MemoryBudget(512_000))
                .ok().toOptional().orElseThrow();
        return new ShelterPlacementJournal.SavedPlan(new UUID(1,2), new UUID(3,4), new UUID(5,6),
                new Revision(7), WORLD, requirements);
    }

    private static ShelterBuildSite.Schedule schedule(ShelterPlacementJournal.SavedPlan approved) {
        var permanent = ShelterBuildSite.plan(approved.requirements().plan(), SITE, REFUGE, 512,
                new MemoryBudget(512_000), COBBLE::equals,
                p -> p.y() == 63 || (p.y() == 64 && !PLOT.contains(p))
                        ? ShelterBuildSite.Sample.SOLID_SUPPORT : ShelterBuildSite.Sample.OPEN)
                .ok().toOptional().orElseThrow();
        return new ShelterBuildSite.Schedule(List.of(A, B), permanent, List.of(B, A));
    }

    @Test
    void repairsMissingRequiredSupportBeforeBuildingAndNeverRepairsDuringCleanup() {
        var approved = approved();
        var order = bind(approved, REFUGE, SITE, schedule(approved)).ok().toOptional().orElseThrow();
        var id = order.identity();
        assertEquals(approved.order(), id.order());
        assertEquals(approved.settlement(), id.settlement());
        assertEquals(approved.worker(), id.worker());
        assertEquals(approved.approval(), id.approval());
        assertEquals(approved.dimension(), id.dimension());
        assertEquals(new Decision(Kind.INSTALL, some(A)),
                order.next(id, new Progress(0, false, 0), p -> Observation.ABSENT).ok().toOptional().orElseThrow());
        assertEquals(new Decision(Kind.INSTALL, some(B)),
                order.next(id, new Progress(1, false, 0), p -> p.equals(A.point()) ? Observation.OWNED : Observation.ABSENT).ok().toOptional().orElseThrow());
        assertEquals(new Decision(Kind.REPAIR, some(A)),
                order.next(id, new Progress(2, false, 0), p -> p.equals(A.point()) ? Observation.ABSENT : Observation.OWNED).ok().toOptional().orElseThrow());
        assertEquals(Kind.BUILD, order.next(id, new Progress(2, false, 0), p -> Observation.OWNED).ok().toOptional().orElseThrow().kind());
        assertEquals(new Decision(Kind.REMOVE, some(B)),
                order.next(id, new Progress(2, true, 0), p -> Observation.OWNED).ok().toOptional().orElseThrow());
        assertEquals(new Decision(Kind.ACKNOWLEDGE_ABSENT, some(A)),
                order.next(id, new Progress(2, true, 1), p -> Observation.ABSENT).ok().toOptional().orElseThrow());
        assertEquals(Kind.COMPLETE, order.next(id, new Progress(2, true, 2), p -> fail("completed order must not read terrain")).ok().toOptional().orElseThrow().kind());
        for (var observation : List.of(Observation.UNKNOWN, Observation.FOREIGN)) {
            for (var progress : List.of(new Progress(0, false, 0), new Progress(1, false, 0),
                    new Progress(2, true, 0))) {
                assertEquals(Failure.UNVERIFIED, order.next(id, progress, p -> observation)
                        .err().toOptional().orElseThrow());
            }
        }
        assertEquals(Failure.UNVERIFIED, order.next(id, new Progress(0, false, 0), p -> Observation.OWNED)
                .err().toOptional().orElseThrow());
        var stale = new Identity(id.order(), id.settlement(), id.worker(), new Revision(8), id.dimension());
        assertEquals(Failure.STALE_ORDER, order.next(stale, new Progress(0, false, 0), p -> fail("stale identity")).err().toOptional().orElseThrow());
        for (var invalid : List.of(new Progress(-1, false, 0), new Progress(3, false, 0),
                new Progress(2, true, -1), new Progress(2, true, 3), new Progress(1, true, 0),
                new Progress(2, false, 1))) {
            assertEquals(Failure.INVALID_PROGRESS, order.next(id, invalid, p -> fail("invalid progress"))
                    .err().toOptional().orElseThrow());
        }
    }

    @Test
    void refusesInvalidGeometryAndPartialCleanupBeforeCreatingAnOrder() {
        var approved = approved();
        var good = schedule(approved);
        var permanent = good.permanent();
        for (var invalid : List.of(new ShelterBuildSite.Schedule(List.of(), permanent, List.of()),
                new ShelterBuildSite.Schedule(List.of(A, B), permanent, List.of(A)),
                new ShelterBuildSite.Schedule(List.of(A, B), permanent, List.of(A, B)),
                new ShelterBuildSite.Schedule(List.of(A, A), permanent, List.of(A, A)),
                new ShelterBuildSite.Schedule(java.util.Collections.nCopies(17, A), permanent,
                        java.util.Collections.nCopies(17, A)),
                new ShelterBuildSite.Schedule(List.of(A), List.of(), List.of(A)),
                new ShelterBuildSite.Schedule(List.of(A), permanent.subList(1, permanent.size()), List.of(A)))) {
            assertEquals(Failure.INVALID_SCHEDULE, bind(approved, REFUGE, SITE, invalid).err().toOptional().orElseThrow());
        }
        for (var action : List.of(
                new ShelterBuildSite.SupportAction(ORIGIN, REFUGE),
                new ShelterBuildSite.SupportAction(new BlockPoint(5, 64, 10), REFUGE),
                new ShelterBuildSite.SupportAction(A.point(), new BlockPoint(5, 65, 9)),
                new ShelterBuildSite.SupportAction(A.point(), new BlockPoint(7, 63, 9)),
                new ShelterBuildSite.SupportAction(A.point(), new BlockPoint(7, 69, 9)),
                new ShelterBuildSite.SupportAction(A.point(), new BlockPoint(14, 65, 14)),
                new ShelterBuildSite.SupportAction(A.point(), A.point()))) {
            var invalid = new ShelterBuildSite.Schedule(List.of(action), permanent, List.of(action));
            assertEquals(Failure.INVALID_SCHEDULE, bind(approved, REFUGE, SITE, invalid).err().toOptional().orElseThrow());
        }
        for (var site : List.of(new Cuboid(new BlockPoint(9, 63, 6), SITE.max()),
                new Cuboid(SITE.min(), new BlockPoint(11, 69, 14)), PLOT)) {
            assertEquals(Failure.INVALID_SCHEDULE, bind(approved, REFUGE, site, good).err().toOptional().orElseThrow());
        }
        var invalidRemove = new ShelterBuildSite.Schedule(List.of(A), permanent,
                List.of(new ShelterBuildSite.SupportAction(A.point(), A.point())));
        assertEquals(Failure.INVALID_SCHEDULE, bind(approved, REFUGE, SITE, invalidRemove).err().toOptional().orElseThrow());
        assertThrows(NullPointerException.class, () -> bind(null, REFUGE, SITE, good));
        assertThrows(NullPointerException.class, () -> bind(approved, null, SITE, good));
        assertThrows(NullPointerException.class, () -> bind(approved, REFUGE, null, good));
        assertThrows(NullPointerException.class, () -> bind(approved, REFUGE, SITE, null));
    }

    @Test
    void exposesOnlyTheExactPredecessorsInstallOrRepairToTheNativeHost() {
        var approved = approved();
        var schedule = schedule(approved);
        var order = bind(approved, REFUGE, SITE, schedule).ok().toOptional().orElseThrow();
        var another = bind(approved, REFUGE, SITE, schedule).ok().toOptional().orElseThrow();
        assertEquals(REFUGE, order.refuge());
        var id = order.identity();
        var before = new Checkpoint(id, new Progress(0, false, 0), 0);
        var first = order.prepare(before, p -> Observation.ABSENT).ok().toOptional().orElseThrow();
        assertEquals(some(A), order.pendingInstallation(before, first));
        assertTrue(another.pendingInstallation(before, first).isNone());
        assertTrue(order.pendingInstallation(new Checkpoint(id, before.progress(), 1), first).isNone());

        var after = new Checkpoint(id, new Progress(2, false, 0), 2);
        var repair = order.prepare(after, p -> Observation.ABSENT).ok().toOptional().orElseThrow();
        assertEquals(some(A), order.pendingInstallation(after, repair));
        var build = order.prepare(after, p -> Observation.OWNED).ok().toOptional().orElseThrow();
        assertTrue(order.pendingInstallation(after, build).isNone());

        var clean = new Checkpoint(id, new Progress(2, true, 0), 3);
        var remove = order.prepare(clean, p -> Observation.OWNED).ok().toOptional().orElseThrow();
        assertTrue(order.pendingInstallation(clean, remove).isNone());
    }

    @Test
    void confirmsOnlyExactPreparedEffectsAndVersionsIncludingRepair() {
        var approved = approved();
        var order = bind(approved, REFUGE, SITE, schedule(approved)).ok().toOptional().orElseThrow();
        var start = new Checkpoint(order.identity(), new Progress(0, false, 0), 0);
        var installA = order.prepare(start, p -> Observation.ABSENT).ok().toOptional().orElseThrow();
        assertEquals(Kind.INSTALL, installA.decision().kind());
        assertEquals(Failure.INVALID_CONFIRMATION,
                order.confirm(start, installA, Confirmation.SUPPORT_ABSENT).err().toOptional().orElseThrow());
        var other = bind(approved, REFUGE, SITE, schedule(approved)).ok().toOptional().orElseThrow();
        assertEquals(Failure.STALE_CHECKPOINT,
                other.confirm(start, installA, Confirmation.SUPPORT_PRESENT).err().toOptional().orElseThrow());
        var one = order.confirm(start, installA, Confirmation.SUPPORT_PRESENT).ok().toOptional().orElseThrow();
        assertEquals(new Checkpoint(order.identity(), new Progress(1, false, 0), 1), one);
        assertEquals(Failure.STALE_CHECKPOINT,
                order.confirm(one, installA, Confirmation.SUPPORT_PRESENT).err().toOptional().orElseThrow());

        var installB = order.prepare(one, p -> p.equals(A.point()) ? Observation.OWNED : Observation.ABSENT)
                .ok().toOptional().orElseThrow();
        assertEquals(Kind.INSTALL, installB.decision().kind());
        var two = order.confirm(one, installB, Confirmation.SUPPORT_PRESENT).ok().toOptional().orElseThrow();
        var repair = order.prepare(two, p -> p.equals(A.point()) ? Observation.ABSENT : Observation.OWNED)
                .ok().toOptional().orElseThrow();
        assertEquals(Kind.REPAIR, repair.decision().kind());
        assertEquals(Failure.INVALID_CONFIRMATION,
                order.confirm(two, repair, Confirmation.PERMANENT_VERIFIED).err().toOptional().orElseThrow());
        var repaired = order.confirm(two, repair, Confirmation.SUPPORT_PRESENT).ok().toOptional().orElseThrow();
        assertEquals(two.progress(), repaired.progress());
        assertEquals(3L, repaired.serial());
        assertEquals(Failure.STALE_CHECKPOINT,
                order.confirm(repaired, repair, Confirmation.SUPPORT_PRESENT).err().toOptional().orElseThrow());

        var build = order.prepare(repaired, p -> Observation.OWNED).ok().toOptional().orElseThrow();
        assertEquals(Kind.BUILD, build.decision().kind());
        assertEquals(Failure.INVALID_CONFIRMATION,
                order.confirm(repaired, build, Confirmation.SUPPORT_PRESENT).err().toOptional().orElseThrow());
        var built = order.confirm(repaired, build, Confirmation.PERMANENT_VERIFIED).ok().toOptional().orElseThrow();
        assertEquals(new Progress(2, true, 0), built.progress());

        var remove = order.prepare(built, p -> Observation.OWNED).ok().toOptional().orElseThrow();
        assertEquals(new Decision(Kind.REMOVE, some(B)), remove.decision());
        assertEquals(Failure.INVALID_CONFIRMATION,
                order.confirm(built, remove, Confirmation.SUPPORT_PRESENT).err().toOptional().orElseThrow());
        var removed = order.confirm(built, remove, Confirmation.SUPPORT_ABSENT).ok().toOptional().orElseThrow();
        var absent = order.prepare(removed, p -> Observation.ABSENT).ok().toOptional().orElseThrow();
        assertEquals(new Decision(Kind.ACKNOWLEDGE_ABSENT, some(A)), absent.decision());
        var finished = order.confirm(removed, absent, Confirmation.SUPPORT_ABSENT).ok().toOptional().orElseThrow();
        assertEquals(new Checkpoint(order.identity(), new Progress(2, true, 2), 6), finished);
        var complete = order.prepare(finished, p -> fail("terminal cursor")).ok().toOptional().orElseThrow();
        assertEquals(Kind.COMPLETE, complete.decision().kind());
        assertEquals(Failure.INVALID_CONFIRMATION,
                order.confirm(finished, complete, Confirmation.SUPPORT_ABSENT).err().toOptional().orElseThrow());

        for (long serial : new long[] {-1L, Long.MAX_VALUE}) {
            assertEquals(Failure.INVALID_PROGRESS, order.prepare(new Checkpoint(order.identity(), start.progress(), serial), p -> fail("invalid serial")).err().toOptional().orElseThrow());
        }
    }



    @Test
    void rejectsImpossibleCheckpointSerialsBeforeReadingTerrainOrPublishing(@TempDir Path directory)
            throws IOException {
        var approved = approved();
        var schedule = schedule(approved);
        var order = bind(approved, REFUGE, SITE, schedule).ok().toOptional().orElseThrow();
        var id = order.identity();
        var path = directory.resolve("invalid.lrsc");
        for (var invalid : List.of(
                new Checkpoint(id, new Progress(0, false, 0), 1),
                new Checkpoint(id, new Progress(1, false, 0), 0),
                new Checkpoint(id, new Progress(2, false, 0), 1),
                new Checkpoint(id, new Progress(2, true, 0), 2),
                new Checkpoint(id, new Progress(2, true, 1), 3),
                new Checkpoint(id, new Progress(2, true, 2), 4))) {
            assertEquals(Failure.INVALID_PROGRESS, order.prepare(invalid,
                    point -> fail("impossible checkpoint must not read terrain")).err().toOptional().orElseThrow());
            var record = new ShelterPlacementJournal.SavedScaffold(REFUGE, schedule, invalid);
            assertThrows(IOException.class, () -> ShelterPlacementJournal.saveScaffold(path, approved, SITE, record));
            assertFalse(Files.exists(path));
        }

        // A repair advances the serial only. It must remain valid across save/reload.
        var installed = new Checkpoint(id, new Progress(2, false, 0), 2);
        var repair = order.prepare(installed, point -> point.equals(B.point())
                ? Observation.ABSENT : Observation.OWNED).ok().toOptional().orElseThrow();
        assertEquals(new Decision(Kind.REPAIR, some(B)), repair.decision());
        var repaired = order.confirm(installed, repair, Confirmation.SUPPORT_PRESENT).ok().toOptional().orElseThrow();
        assertEquals(installed.progress(), repaired.progress());
        assertEquals(3L, repaired.serial());
        var record = new ShelterPlacementJournal.SavedScaffold(REFUGE, schedule, repaired);
        var checkpointPath = directory.resolve("repaired.lrsc");
        String identity = ShelterPlacementJournal.saveScaffold(checkpointPath, approved, SITE, record);
        var restored = ShelterPlacementJournal.loadScaffold(checkpointPath, approved, SITE, identity);
        assertEquals(record, restored);
        var resumed = bind(approved, restored.refuge(), SITE, restored.schedule()).ok().toOptional().orElseThrow();
        var build = resumed.prepare(restored.checkpoint(), point -> Observation.OWNED).ok().toOptional().orElseThrow();
        assertEquals(Kind.BUILD, build.decision().kind());
        var built = resumed.confirm(restored.checkpoint(), build, Confirmation.PERMANENT_VERIFIED)
                .ok().toOptional().orElseThrow();
        assertEquals(new Progress(2, true, 0), built.progress());
        assertEquals(4L, built.serial());
    }

    @Test
    void refusesForeignOrImpossiblePreparedCursorBeforeObservingSupports() {
        var approved = approved();
        var order = bind(approved, REFUGE, SITE, schedule(approved)).ok().toOptional().orElseThrow();
        var id = order.identity();
        var foreign = new Identity(id.order(), id.settlement(), id.worker(), new Revision(8), id.dimension());
        assertEquals(Failure.STALE_ORDER, order.prepare(new Checkpoint(foreign, new Progress(0, false, 0), 0),
                point -> fail("foreign checkpoint")).err().toOptional().orElseThrow());
        for (var progress : List.of(new Progress(-1, false, 0), new Progress(3, false, 0),
                new Progress(2, true, -1), new Progress(2, true, 3), new Progress(1, true, 0),
                new Progress(2, false, 1))) {
            assertEquals(Failure.INVALID_PROGRESS, order.prepare(new Checkpoint(id, progress, 10),
                    point -> fail("invalid progress")).err().toOptional().orElseThrow());
        }
    }

    @Test
    void authoredSupportPointsKeepExactOrderAndNeverOccupyTheWorkersHead() {
        var approved = approved();
        var schedule = schedule(approved);
        var order = bind(approved, REFUGE, SITE, schedule).ok().toOptional().orElseThrow();
        assertEquals(2, order.supportCount());
        assertEquals(A.point(), order.installPoint(0));
        assertEquals(B.point(), order.installPoint(1));
        assertThrows(IndexOutOfBoundsException.class, () -> order.installPoint(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> order.installPoint(order.supportCount()));

        var head = new BlockPoint(REFUGE.x(), REFUGE.y() + 1, REFUGE.z());
        var blocked = new ShelterBuildSite.SupportAction(head, REFUGE);
        var invalid = new ShelterBuildSite.Schedule(List.of(blocked), schedule.permanent(), List.of(blocked));
        assertEquals(Failure.INVALID_SCHEDULE, bind(approved, REFUGE, SITE, invalid).err().toOptional().orElseThrow());
    }


    @Test
    void persistsExactSelectedScaffoldScheduleAndResumesRepairOrCleanup(@TempDir Path directory)
            throws IOException {
        var approved = approved();
        var schedule = schedule(approved);
        var order = bind(approved, REFUGE, SITE, schedule).ok().toOptional().orElseThrow();
        var checkpoint = new Checkpoint(order.identity(), new Progress(2, false, 0), 3);
        var saved = new ShelterPlacementJournal.SavedScaffold(REFUGE, schedule, checkpoint);
        var path = directory.resolve("3.lrsc");
        String selected = ShelterPlacementJournal.saveScaffold(path, approved, SITE, saved);
        assertEquals(64, selected.length());
        assertEquals(saved, ShelterPlacementJournal.loadScaffold(path, approved, SITE, selected));
        var loaded = ShelterPlacementJournal.loadScaffold(path, approved, SITE, selected);
        var resumed = bind(approved, loaded.refuge(), SITE, loaded.schedule()).ok().toOptional().orElseThrow();
        assertEquals(new Decision(Kind.REPAIR, some(A)),
                resumed.prepare(loaded.checkpoint(), p -> p.equals(A.point())
                        ? Observation.ABSENT : Observation.OWNED).ok().toOptional().orElseThrow().decision());
        var cleanup = new ShelterPlacementJournal.SavedScaffold(REFUGE, schedule,
                new Checkpoint(order.identity(), new Progress(2, true, 1), 5));
        var later = directory.resolve("5.lrsc");
        String laterIdentity = ShelterPlacementJournal.saveScaffold(later, approved, SITE, cleanup);
        assertNotEquals(selected, laterIdentity);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffold(path, approved, SITE, laterIdentity));
        var restored = ShelterPlacementJournal.loadScaffold(later, approved, SITE, laterIdentity);
        assertEquals(new Decision(Kind.ACKNOWLEDGE_ABSENT, some(A)),
                resumed.prepare(restored.checkpoint(), p -> Observation.ABSENT)
                        .ok().toOptional().orElseThrow().decision());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveScaffold(path, approved, SITE, cleanup));
        assertEquals(saved, ShelterPlacementJournal.loadScaffold(path, approved, SITE, selected));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffold(path, approved, SITE, "invalid"));
        var changedTerritory = new Cuboid(SITE.min(), new BlockPoint(15, 69, 14));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffold(path, approved, changedTerritory, selected));
        var changedPlan = new ShelterPlacementJournal.SavedPlan(approved.order(), approved.settlement(),
                approved.worker(), new Revision(8), approved.dimension(), approved.requirements());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffold(path, changedPlan, SITE, selected));
        byte[] bytes = Files.readAllBytes(path);
        bytes[bytes.length / 2] ^= 1;
        Files.write(path, bytes);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffold(path, approved, SITE, selected));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffold(directory.resolve("missing"), approved, SITE, selected));
    }

    @Test
    void selectedInstallCanBeReadBackButCannotAuthorizeAnotherTicketOrCursor(@TempDir Path directory)
            throws IOException {
        var approved = approved();
        var schedule = schedule(approved);
        var order = bind(approved, REFUGE, SITE, schedule).ok().toOptional().orElseThrow();
        var before = new Checkpoint(order.identity(), new Progress(0, false, 0), 0);
        var prepared = order.prepare(before, p -> Observation.ABSENT).ok().toOptional().orElseThrow();
        var saved = new ShelterPlacementJournal.SavedScaffold(REFUGE, schedule, before);
        var checkpointPath = directory.resolve("checkpoint.lrsc");
        String selected = ShelterPlacementJournal.saveScaffold(checkpointPath, approved, SITE, saved);
        var permitPath = directory.resolve("pending.lrsf");
        var token = new UUID(9, 7);
        String permitId = ShelterPlacementJournal.saveScaffoldInstall(permitPath, approved, SITE,
                selected, order, before, prepared, token);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveScaffoldInstall(permitPath, approved, SITE,
                selected, order, before, prepared, token));
        var cold = ShelterPlacementJournal.loadScaffold(checkpointPath, approved, SITE, selected);
        var freshOrder = bind(approved, cold.refuge(), SITE, cold.schedule()).ok().toOptional().orElseThrow();
        var fresh = freshOrder.prepare(cold.checkpoint(), p -> Observation.ABSENT).ok().toOptional().orElseThrow();
        var permit = ShelterPlacementJournal.loadScaffoldInstall(permitPath, checkpointPath, approved, SITE,
                selected, permitId, freshOrder, cold.checkpoint(), fresh, token);
        assertEquals(token, permit.token());
        assertTrue(permit.matches(freshOrder, cold.checkpoint(), fresh, SITE));
        assertFalse(permit.matches(order, before, prepared, SITE));
        assertFalse(permit.matches(freshOrder, before, prepared, SITE));
        var changedTerritory = new Cuboid(SITE.min(), new BlockPoint(15, 69, 14));
        assertFalse(permit.matches(freshOrder, before, fresh, changedTerritory));

        var after = order.confirm(before, prepared, Confirmation.SUPPORT_PRESENT).ok().toOptional().orElseThrow();
        var next = order.prepare(after, p -> p.equals(A.point()) ? Observation.OWNED : Observation.ABSENT)
                .ok().toOptional().orElseThrow();
        assertFalse(permit.matches(freshOrder, after, fresh, SITE));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveScaffoldInstall(
                directory.resolve("wrong-cursor"), approved, SITE, selected, order, after, next, token));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffoldInstall(permitPath, checkpointPath,
                approved, SITE, selected, permitId, freshOrder, cold.checkpoint(), fresh, new UUID(9, 8)));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffoldInstall(permitPath,
                directory.resolve("missing"), approved, SITE, selected, permitId, freshOrder,
                cold.checkpoint(), fresh, token));

        var alternate = directory.resolve("alternate.lrsf");
        ShelterPlacementJournal.saveScaffoldInstall(alternate, approved, SITE, selected,
                order, before, prepared, new UUID(9, 8));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffoldInstall(alternate, checkpointPath,
                approved, SITE, selected, permitId, order, before, prepared, token));
    }

    @Test
    void receiptBindsExactInstallAndDurableSuccessorWithoutOverwritingEither(@TempDir Path directory)
            throws IOException {
        var approved = approved();
        var schedule = schedule(approved);
        var order = bind(approved, REFUGE, SITE, schedule).ok().toOptional().orElseThrow();
        var before = new Checkpoint(order.identity(), new Progress(0, false, 0), 0);
        var prepared = order.prepare(before, p -> Observation.ABSENT).ok().toOptional().orElseThrow();
        var previous = directory.resolve("before.lrsc");
        String selected = ShelterPlacementJournal.saveScaffold(previous, approved, SITE,
                new ShelterPlacementJournal.SavedScaffold(REFUGE, schedule, before));
        var pending = directory.resolve("install.lrsf");
        var token = new UUID(9, 7);
        String install = ShelterPlacementJournal.saveScaffoldInstall(pending, approved, SITE,
                selected, order, before, prepared, token);
        var permit = ShelterPlacementJournal.loadScaffoldInstall(pending, previous, approved, SITE,
                selected, install, order, before, prepared, token);
        assertEquals(approved.dimension(), permit.dimension());
        assertEquals(approved.order(), permit.orderId());
        assertEquals(A.point(), permit.target());
        var after = order.confirm(before, prepared, Confirmation.SUPPORT_PRESENT).ok().toOptional().orElseThrow();
        assertEquals(after, permit.expectedSuccessor());
        var successor = new ShelterPlacementJournal.SavedScaffold(REFUGE, schedule, after);
        var successorFile = directory.resolve("after.lrsc");
        String successorId = ShelterPlacementJournal.saveScaffold(successorFile, approved, SITE, successor);
        var receiptFile = directory.resolve("receipt.lr");
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffoldReceipt(receiptFile,
                successorFile, approved, SITE, permit, successorId));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveScaffoldReceipt(receiptFile,
                previous, approved, SITE, permit, selected));
        assertFalse(Files.exists(receiptFile));
        var changedTerritory = new Cuboid(SITE.min(), new BlockPoint(15, 69, 14));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifiedScaffoldSuccessor(successorFile,
                approved, changedTerritory, permit, successorId));
        assertEquals(successor, ShelterPlacementJournal.verifiedScaffoldSuccessor(successorFile,
                approved, SITE, permit, successorId));
        var receipt = ShelterPlacementJournal.saveScaffoldReceipt(receiptFile, successorFile,
                approved, SITE, permit, successorId);
        assertEquals(install, receipt.installIdentity());
        assertEquals(successorId, receipt.successorIdentity());
        assertEquals(after, receipt.successor());
        assertEquals(receipt, ShelterPlacementJournal.loadScaffoldReceipt(receiptFile, successorFile,
                approved, SITE, permit, successorId));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveScaffoldReceipt(receiptFile,
                successorFile, approved, SITE, permit, successorId));

        var anotherPending = directory.resolve("another.lrsf");
        var anotherToken = new UUID(9, 8);
        String anotherInstall = ShelterPlacementJournal.saveScaffoldInstall(anotherPending, approved, SITE,
                selected, order, before, prepared, anotherToken);
        var anotherPermit = ShelterPlacementJournal.loadScaffoldInstall(anotherPending, previous, approved, SITE,
                selected, anotherInstall, order, before, prepared, anotherToken);
        assertNotEquals(install, anotherInstall);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffoldReceipt(receiptFile,
                successorFile, approved, SITE, anotherPermit, successorId));
        assertEquals(receipt, ShelterPlacementJournal.loadScaffoldReceipt(receiptFile, successorFile,
                approved, SITE, permit, successorId));
        assertEquals(before, ShelterPlacementJournal.loadScaffold(previous, approved, SITE, selected).checkpoint());
        assertEquals(successor, ShelterPlacementJournal.loadScaffold(successorFile, approved, SITE, successorId));
        byte[] damaged = Files.readAllBytes(receiptFile);
        damaged[damaged.length / 2] ^= 1;
        Files.write(receiptFile, damaged);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffoldReceipt(receiptFile,
                successorFile, approved, SITE, permit, successorId));
    }

    @Test
    void repairReceiptBindsNewSerialWithoutAdvancingInstalledCount(@TempDir Path directory)
            throws IOException {
        var approved = approved();
        var schedule = schedule(approved);
        var order = bind(approved, REFUGE, SITE, schedule).ok().toOptional().orElseThrow();
        var before = new Checkpoint(order.identity(), new Progress(2, false, 0), 2);
        var repair = order.prepare(before, p -> p.equals(A.point()) ? Observation.ABSENT : Observation.OWNED)
                .ok().toOptional().orElseThrow();
        assertEquals(Kind.REPAIR, repair.decision().kind());
        var previous = directory.resolve("before.lrsc");
        String selected = ShelterPlacementJournal.saveScaffold(previous, approved, SITE,
                new ShelterPlacementJournal.SavedScaffold(REFUGE, schedule, before));
        var pending = directory.resolve("repair.lrsf");
        var token = new UUID(11, 12);
        String identity = ShelterPlacementJournal.saveScaffoldInstall(pending, approved, SITE,
                selected, order, before, repair, token);
        var permit = ShelterPlacementJournal.loadScaffoldInstall(pending, previous, approved, SITE,
                selected, identity, order, before, repair, token);
        var after = permit.expectedSuccessor();
        assertEquals(before.progress(), after.progress());
        assertEquals(3L, after.serial());
        assertEquals(A.point(), permit.target());
        var next = directory.resolve("after.lrsc");
        String nextId = ShelterPlacementJournal.saveScaffold(next, approved, SITE,
                new ShelterPlacementJournal.SavedScaffold(REFUGE, schedule, after));
        var receiptFile = directory.resolve("repair.receipt");
        var receipt = ShelterPlacementJournal.saveScaffoldReceipt(receiptFile, next, approved, SITE, permit, nextId);
        assertEquals(after, receipt.successor());
        assertEquals(receipt, ShelterPlacementJournal.loadScaffoldReceipt(receiptFile, next, approved, SITE, permit, nextId));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffoldInstall(pending, previous,
                approved, SITE, selected, "invalid", order, before, repair, token));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffoldInstall(directory.resolve("missing"),
                previous, approved, SITE, selected, identity, order, before, repair, token));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffoldInstall(pending, next,
                approved, SITE, nextId, identity, order, before, repair, token));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveScaffoldInstall(directory.resolve("invalid"),
                approved, SITE, "invalid", order, before, repair, token));
        assertEquals(before, ShelterPlacementJournal.loadScaffold(previous, approved, SITE, selected).checkpoint());
    }

    private static ShelterPlacementJournal.SelectedCheckpoint selectedCheckpoint(
            ShelterPlacementJournal.SavedPlan approved, ShelterSelectedApproach selected, int ordinal) {
        var entry = selected.scheduledPlacement(ordinal).toOptional().orElseThrow();
        var index = entry.placement().cellIndex();
        var cell = approved.requirements().plan().cellAt(index);
        var cost = approved.requirements().costAt(index).toOptional().orElseThrow();
        var intent = new ShelterPlacementIntent(approved.order(), approved.settlement(), approved.worker(),
                approved.approval(), index, approved.dimension(), cell.point(),
                new NamespacedId("minecraft", "air"), cell.block().toOptional().orElseThrow(),
                REFUGE, 0, cost.item(), 8, cost.itemsPerCell());
        return new ShelterPlacementJournal.SelectedCheckpoint(entry.sequenceIdentity(), ordinal, intent);
    }

    @Test
    void selectedPlacementReceiptsNeverSkipOrReplayPaidOrdinals(@TempDir Path directory) throws IOException {
        var approved = approved();
        var saved = new ShelterPlacementJournal.SavedSchedule(REFUGE, schedule(approved).permanent());
        var sequence = directory.resolve("sequence.lr");
        var identity = ShelterPlacementJournal.saveSchedule(sequence, approved, saved);
        var selected = ShelterSelectedApproach.load(sequence, approved, identity);
        var first = selectedCheckpoint(approved, selected, 0);
        var second = selectedCheckpoint(approved, selected, 1);
        var third = selectedCheckpoint(approved, selected, 2);
        var absent = io.github.f000nkkk.livingrealms.foundation.prelude.Prelude
                .<ShelterPlacementJournal.SelectedCheckpoint>none();
        assertThrows(IllegalArgumentException.class, () ->
                new ShelterPlacementJournal.SelectedCheckpoint("bad", 0, first.intent()));
        assertThrows(IllegalArgumentException.class, () ->
                new ShelterPlacementJournal.SelectedCheckpoint(identity, -1, first.intent()));
        assertThrows(IllegalArgumentException.class, () ->
                new ShelterPlacementJournal.SelectedCheckpoint(identity, Integer.MAX_VALUE, first.intent()));
        assertTrue(selected.scheduledPlacement(-1).isNone());
        assertTrue(selected.scheduledPlacement(saved.placements().size()).isNone());
        assertTrue(selected.scheduledPlacement(0).toOptional().orElseThrow().predecessorCellIndex().isNone());
        assertEquals(first.intent().cellIndex(), selected.scheduledPlacement(1).toOptional().orElseThrow()
                .predecessorCellIndex().toOptional().orElseThrow());
        var receipt = directory.resolve("selected.receipt");
        var pending0 = directory.resolve("pending0.lr");
        var pending1 = directory.resolve("pending1.lr");
        var pending2 = directory.resolve("pending2.lr");
        ShelterPlacementJournal.save(pending0, first.intent());
        ShelterPlacementJournal.save(pending1, second.intent());
        ShelterPlacementJournal.save(pending2, third.intent());
        assertThrows(IOException.class, () ->
                ShelterPlacementJournal.advanceSelectedCheckpoint(receipt, pending1, selected, absent, second));
        assertThrows(IOException.class, () ->
                ShelterPlacementJournal.advanceSelectedCheckpoint(receipt, pending1, selected, absent, first));
        assertFalse(Files.exists(receipt));
        ShelterPlacementJournal.advanceSelectedCheckpoint(receipt, pending0, selected, absent, first);
        assertEquals(first, ShelterPlacementJournal.loadSelectedCheckpoint(receipt, selected));
        assertThrows(IOException.class, () ->
                ShelterPlacementJournal.advanceSelectedCheckpoint(receipt, pending2, selected, some(first), third));
        assertThrows(IOException.class, () ->
                ShelterPlacementJournal.advanceSelectedCheckpoint(receipt, pending0, selected, absent, first));
        assertEquals(first, ShelterPlacementJournal.loadSelectedCheckpoint(receipt, selected));
        ShelterPlacementJournal.advanceSelectedCheckpoint(receipt, pending1, selected, some(first), second);
        assertEquals(second, ShelterPlacementJournal.loadSelectedCheckpoint(receipt, selected));
        assertThrows(IOException.class, () ->
                ShelterPlacementJournal.advanceSelectedCheckpoint(receipt, pending1, selected, some(first), second));
        assertEquals(second, ShelterPlacementJournal.loadSelectedCheckpoint(receipt, selected));
        var seen = new ArrayList<BlockPoint>();
        assertTrue(selected.verifySavedPredecessors(second, (dimension, cell) -> {
            assertEquals(WORLD, dimension);
            seen.add(cell.point());
            return ShelterPlacementJournal.PrefixObservation.MATCH;
        }));
        assertEquals(List.of(first.intent().target()), seen);
        assertFalse(selected.verifySavedPredecessors(second, (dimension, cell) ->
                ShelterPlacementJournal.PrefixObservation.UNAVAILABLE));
        ShelterPlacementJournal.advanceSelectedCheckpoint(receipt, pending2, selected, some(second), third);
        assertEquals(third, ShelterPlacementJournal.loadSelectedCheckpoint(receipt, selected));
        var bytes = Files.readAllBytes(receipt);
        bytes[bytes.length / 2] ^= 1;
        Files.write(receipt, bytes);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadSelectedCheckpoint(receipt, selected));
    }

    @Test
    void rejectsImpossibleScaffoldCheckpointsBeforePublishing(@TempDir Path directory) {
        var approved = approved();
        var schedule = schedule(approved);
        var order = bind(approved, REFUGE, SITE, schedule).ok().toOptional().orElseThrow();
        var path = directory.resolve("invalid.lrsc");
        var id = order.identity();
        var stale = new Identity(id.order(), id.settlement(), id.worker(), new Revision(8), id.dimension());
        for (var checkpoint : List.of(
                new Checkpoint(id, new Progress(-1, false, 0), 0),
                new Checkpoint(id, new Progress(3, false, 0), 3),
                new Checkpoint(id, new Progress(1, true, 0), 2),
                new Checkpoint(id, new Progress(2, false, 1), 3),
                new Checkpoint(id, new Progress(2, true, 3), 6),
                new Checkpoint(id, new Progress(2, true, -1), 3),
                new Checkpoint(id, new Progress(2, true, 1), 3),
                new Checkpoint(id, new Progress(0, false, 0), 1),
                new Checkpoint(id, new Progress(0, false, 0), -1),
                new Checkpoint(stale, new Progress(0, false, 0), 0),
                new Checkpoint(id, null, 0))) {
            var saved = new ShelterPlacementJournal.SavedScaffold(REFUGE, schedule, checkpoint);
            assertThrows(IOException.class, () -> ShelterPlacementJournal.saveScaffold(path, approved, SITE, saved));
            assertFalse(Files.exists(path));
        }
        var invalidSchedule = new ShelterBuildSite.Schedule(List.of(), schedule.permanent(), List.of());
        var empty = new ShelterPlacementJournal.SavedScaffold(REFUGE, invalidSchedule,
                new Checkpoint(id, new Progress(0, false, 0), 0));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveScaffold(path, approved, SITE, empty));
        assertFalse(Files.exists(path));
    }


    @Test
    void malformedScaffoldCountsAndCompletionFlagCannotBecomeSelectedWork(@TempDir Path directory)
            throws IOException {
        var approved = approved();
        var schedule = schedule(approved);
        var order = bind(approved, REFUGE, SITE, schedule).ok().toOptional().orElseThrow();
        var checkpoint = new Checkpoint(order.identity(), new Progress(0, false, 0), 0);
        var saved = new ShelterPlacementJournal.SavedScaffold(REFUGE, schedule, checkpoint);
        var path = directory.resolve("checkpoint.lrsc");
        String identity = ShelterPlacementJournal.saveScaffold(path, approved, SITE, saved);
        byte[] intact = Files.readAllBytes(path);
        // Published LRSC layout: magic/version, plan SHA-256, three points,
        // support count and pairs of points, permanent count and placements.
        int pointBytes = 3 * Integer.BYTES;
        int installCount = 2 * Integer.BYTES + 32 + 3 * pointBytes;
        int permanentCount = installCount + Integer.BYTES + schedule.install().size() * 2 * pointBytes;
        int removeCount = permanentCount + Integer.BYTES
                + schedule.permanent().size() * (Integer.BYTES + pointBytes);
        for (int offset : new int[]{installCount, removeCount}) {
            for (int count : new int[]{0, ShelterBuildSite.MAX_TEMPORARY_SUPPORTS + 1}) {
                byte[] malformed = intact.clone();
                ByteBuffer.wrap(malformed).putInt(offset, count);
                writeWithValidChecksum(path, malformed);
                assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffold(
                        path, approved, SITE, identity));
                assertArrayEquals(malformed, Files.readAllBytes(path));
            }
        }
        for (int count : new int[]{0, Integer.MAX_VALUE}) {
            byte[] malformed = intact.clone();
            ByteBuffer.wrap(malformed).putInt(permanentCount, count);
            writeWithValidChecksum(path, malformed);
            assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffold(path, approved, SITE, identity));
        }
        byte[] invalidFlag = intact.clone();
        int completionOffset = intact.length - Integer.BYTES - Long.BYTES - Integer.BYTES - Byte.BYTES;
        invalidFlag[completionOffset] = 2;
        writeWithValidChecksum(path, invalidFlag);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffold(path, approved, SITE, identity));
        Files.write(path, intact);
        assertEquals(saved, ShelterPlacementJournal.loadScaffold(path, approved, SITE, identity));
        var changedMinimum = new Cuboid(new BlockPoint(5, 63, 6), SITE.max());
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffold(
                path, approved, changedMinimum, identity));
    }

    private static void writeWithValidChecksum(Path path, byte[] bytes) throws IOException {
        int length = bytes.length - Integer.BYTES;
        var crc = new CRC32C();
        crc.update(bytes, 0, length);
        ByteBuffer.wrap(bytes).putInt(length, (int) crc.getValue());
        Files.write(path, bytes);
    }

    @Test
    void retainedInstallRequiresExactPendingFileAndSelectedSchedule(@TempDir Path directory)
            throws IOException {
        var approved = approved();
        var schedule = schedule(approved);
        var order = bind(approved, REFUGE, SITE, schedule).ok().toOptional().orElseThrow();
        var before = new Checkpoint(order.identity(), new Progress(0, false, 0), 0);
        var prepared = order.prepare(before, p -> Observation.ABSENT).ok().toOptional().orElseThrow();
        var checkpoint = directory.resolve("selected.lrsc");
        String selected = ShelterPlacementJournal.saveScaffold(checkpoint, approved, SITE,
                new ShelterPlacementJournal.SavedScaffold(REFUGE, schedule, before));
        var pending = directory.resolve("pending.lrsf");
        var token = new UUID(9, 7);
        String identity = ShelterPlacementJournal.saveScaffoldInstall(pending, approved, SITE,
                selected, order, before, prepared, token);
        var permit = ShelterPlacementJournal.loadScaffoldInstall(pending, checkpoint, approved, SITE,
                selected, identity, order, before, prepared, token);
        ShelterPlacementJournal.verifyScaffoldInstall(pending, checkpoint, approved, SITE, selected, permit);
        byte[] original = Files.readAllBytes(pending);
        var another = directory.resolve("other.lrsf");
        ShelterPlacementJournal.saveScaffoldInstall(another, approved, SITE, selected,
                order, before, prepared, new UUID(9, 8));
        byte[] replacement = Files.readAllBytes(another);
        Files.write(pending, replacement);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyScaffoldInstall(
                pending, checkpoint, approved, SITE, selected, permit));
        assertArrayEquals(replacement, Files.readAllBytes(pending));
        Files.write(pending, original);

        var swapped = new ShelterBuildSite.Schedule(List.of(B, A), schedule.permanent(), List.of(A, B));
        var otherCheckpoint = directory.resolve("other.lrsc");
        String otherIdentity = ShelterPlacementJournal.saveScaffold(otherCheckpoint, approved, SITE,
                new ShelterPlacementJournal.SavedScaffold(REFUGE, swapped, before));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyScaffoldInstall(
                pending, otherCheckpoint, approved, SITE, otherIdentity, permit));
        var otherRefuge = new BlockPoint(7, 65, 9);
        var refugeCheckpoint = directory.resolve("refuge.lrsc");
        String refugeId = ShelterPlacementJournal.saveScaffold(refugeCheckpoint, approved, SITE,
                new ShelterPlacementJournal.SavedScaffold(otherRefuge, schedule, before));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifyScaffoldInstall(
                pending, refugeCheckpoint, approved, SITE, refugeId, permit));

        var after = permit.expectedSuccessor();
        var successor = directory.resolve("successor.lrsc");
        String successorId = ShelterPlacementJournal.saveScaffold(successor, approved, SITE,
                new ShelterPlacementJournal.SavedScaffold(REFUGE, schedule, after));
        var badSuccessor = directory.resolve("other-successor.lrsc");
        String badSuccessorId = ShelterPlacementJournal.saveScaffold(badSuccessor, approved, SITE,
                new ShelterPlacementJournal.SavedScaffold(REFUGE, swapped, after));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifiedScaffoldSuccessor(
                badSuccessor, approved, SITE, permit, badSuccessorId));
        var alternateRefuge = directory.resolve("refuge-successor.lrsc");
        String alternateRefugeId = ShelterPlacementJournal.saveScaffold(alternateRefuge, approved, SITE,
                new ShelterPlacementJournal.SavedScaffold(otherRefuge, schedule, after));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.verifiedScaffoldSuccessor(
                alternateRefuge, approved, SITE, permit, alternateRefugeId));
        var receiptFile = directory.resolve("receipt.lrsr");
        var receipt = ShelterPlacementJournal.saveScaffoldReceipt(receiptFile, successor, approved, SITE,
                permit, successorId);
        byte[] intactReceipt = Files.readAllBytes(receiptFile);
        byte[] wrongSuccessor = intactReceipt.clone();
        // Change just the successor hash; the install hash and checksum remain valid.
        wrongSuccessor[2 * Integer.BYTES + 32] ^= 1;
        writeWithValidChecksum(receiptFile, wrongSuccessor);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadScaffoldReceipt(
                receiptFile, successor, approved, SITE, permit, successorId));
        assertArrayEquals(wrongSuccessor, Files.readAllBytes(receiptFile));
        Files.write(receiptFile, intactReceipt);
        assertEquals(receipt, ShelterPlacementJournal.loadScaffoldReceipt(
                receiptFile, successor, approved, SITE, permit, successorId));
        ShelterPlacementJournal.verifyScaffoldInstall(pending, checkpoint, approved, SITE, selected, permit);
    }

    @Test
    void scaffoldBuildProposalCannotBePersistedAsInstallPermit(@TempDir Path directory) throws IOException {
        var approved = approved();
        var schedule = schedule(approved);
        var order = bind(approved, REFUGE, SITE, schedule).ok().toOptional().orElseThrow();
        var before = new Checkpoint(order.identity(), new Progress(2, false, 0), 2);
        var build = order.prepare(before, p -> Observation.OWNED).ok().toOptional().orElseThrow();
        assertEquals(Kind.BUILD, build.decision().kind());
        var checkpoint = directory.resolve("checkpoint.lrsc");
        String selected = ShelterPlacementJournal.saveScaffold(checkpoint, approved, SITE,
                new ShelterPlacementJournal.SavedScaffold(REFUGE, schedule, before));
        var pending = directory.resolve("pending.lrsf");
        assertThrows(IOException.class, () -> ShelterPlacementJournal.saveScaffoldInstall(
                pending, approved, SITE, selected, order, before, build, new UUID(9, 7)));
        assertFalse(Files.exists(pending));
    }

    @Test
    void excludesCompetingSitesUntilVerifiedHandoffEvenAcrossOrdinaryAndScaffoldOrders() {
        var approved = approved();
        var schedule = schedule(approved);
        var plain = new ShelterBuildSite.Schedule(List.of(), schedule.permanent(), List.of());
        var claims = new ShelterSiteClaims();
        var lease = claims.reserve(approved, SITE, REFUGE, schedule).ok().toOptional().orElseThrow();
        assertEquals(SITE, lease.site());
        assertEquals(approved.order(), lease.identity().order());
        assertTrue(claims.owns(lease, WORLD, A.point()));
        assertFalse(claims.owns(lease, WORLD, new BlockPoint(15, 64, 9)));
        var otherWorld = new NamespacedId("minecraft", "the_nether");
        assertFalse(claims.owns(lease, otherWorld, A.point()));
        assertEquals(ShelterSiteClaims.Failure.DUPLICATE_ORDER,
                claims.reserve(approved, SITE, REFUGE, plain).err().toOptional().orElseThrow());
        var sameWorker = new ShelterPlacementJournal.SavedPlan(new UUID(10, 1), approved.settlement(),
                approved.worker(), approved.approval(), WORLD, approved.requirements());
        assertEquals(ShelterSiteClaims.Failure.WORKER_BUSY,
                claims.reserve(sameWorker, SITE, REFUGE, plain).err().toOptional().orElseThrow());
        var other = new ShelterPlacementJournal.SavedPlan(new UUID(10, 2), approved.settlement(),
                new UUID(10, 3), approved.approval(), WORLD, approved.requirements());
        assertEquals(ShelterSiteClaims.Failure.OVERLAP,
                claims.reserve(other, SITE, REFUGE, plain).err().toOptional().orElseThrow());
        var dimensionSeparated = new ShelterPlacementJournal.SavedPlan(other.order(), other.settlement(),
                other.worker(), other.approval(), otherWorld, other.requirements());
        var second = claims.reserve(dimensionSeparated, SITE, REFUGE, plain).ok().toOptional().orElseThrow();
        assertTrue(claims.owns(second, otherWorld, ORIGIN));
        assertEquals(ShelterSiteClaims.Failure.UNVERIFIED_RELEASE,
                claims.release(lease, ShelterSiteClaims.Release.UNVERIFIED).err().toOptional().orElseThrow());
        assertEquals(ShelterSiteClaims.Failure.OVERLAP,
                claims.reserve(other, SITE, REFUGE, plain).err().toOptional().orElseThrow());
        assertTrue(claims.release(second, ShelterSiteClaims.Release.CLEARED_AND_HANDED_OFF)
                .ok().toOptional().orElseThrow());
        assertTrue(claims.release(lease, ShelterSiteClaims.Release.CLEARED_AND_HANDED_OFF)
                .ok().toOptional().orElseThrow());
        var next = claims.reserve(other, SITE, REFUGE, plain).ok().toOptional().orElseThrow();
        assertFalse(claims.owns(lease, WORLD, A.point()));
        assertTrue(claims.owns(next, WORLD, A.point()));
        assertEquals(ShelterSiteClaims.Failure.STALE_LEASE,
                claims.release(lease, ShelterSiteClaims.Release.CLEARED_AND_HANDED_OFF).err().toOptional().orElseThrow());
        var separate = new ShelterSiteClaims();
        assertFalse(separate.owns(next, WORLD, ORIGIN));
        assertEquals(ShelterSiteClaims.Failure.STALE_LEASE,
                separate.release(next, ShelterSiteClaims.Release.CLEARED_AND_HANDED_OFF).err().toOptional().orElseThrow());
    }

    @Test
    void rejectsMalformedSitesAndBoundsClaimCapacity() throws InterruptedException {
        var approved = approved();
        var schedule = schedule(approved);
        var claims = new ShelterSiteClaims();
        for (var site : List.of(
                new Cuboid(new BlockPoint(Integer.MIN_VALUE, 63, 6), SITE.max()),
                new Cuboid(new BlockPoint(6, Integer.MIN_VALUE, 6), SITE.max()),
                new Cuboid(new BlockPoint(6, 63, Integer.MIN_VALUE), SITE.max()),
                new Cuboid(new BlockPoint(9, 63, 6), SITE.max()),
                new Cuboid(SITE.min(), new BlockPoint(11, 69, 14)))) {
            assertEquals(ShelterSiteClaims.Failure.INVALID_SITE,
                    claims.reserve(approved, site, REFUGE, schedule).err().toOptional().orElseThrow());
        }
        for (var refuge : List.of(new BlockPoint(5, 65, 10), new BlockPoint(7, 63, 10),
                new BlockPoint(7, 69, 10))) {
            assertEquals(ShelterSiteClaims.Failure.INVALID_SITE,
                    claims.reserve(approved, SITE, refuge, schedule).err().toOptional().orElseThrow());
        }
        for (var invalid : List.of(new ShelterBuildSite.Schedule(List.of(), List.of(), List.of()),
                new ShelterBuildSite.Schedule(List.of(), schedule.permanent(), List.of(A)),
                new ShelterBuildSite.Schedule(List.of(A), schedule.permanent(), List.of(B)))) {
            assertEquals(ShelterSiteClaims.Failure.INVALID_SCHEDULE,
                    claims.reserve(approved, SITE, REFUGE, invalid).err().toOptional().orElseThrow());
        }
        var leases = new ArrayList<ShelterSiteClaims.Lease>();
        for (int i = 0; i < ShelterSiteClaims.CAPACITY; i++) {
            var order = new ShelterPlacementJournal.SavedPlan(new UUID(20, i), approved.settlement(),
                    new UUID(21, i), approved.approval(), new NamespacedId("test", "world_" + i),
                    approved.requirements());
            leases.add(claims.reserve(order, SITE, REFUGE, schedule).ok().toOptional().orElseThrow());
        }
        assertEquals(ShelterSiteClaims.Failure.CAPACITY,
                claims.reserve(approved, SITE, REFUGE, schedule).err().toOptional().orElseThrow());
        var rejected = new java.util.concurrent.atomic.AtomicReference<Throwable>();
        var thread = new Thread(() -> {
            try { claims.reserve(approved, SITE, REFUGE, schedule); }
            catch (Throwable failure) { rejected.set(failure); }
        });
        thread.start();
        thread.join();
        assertInstanceOf(IllegalStateException.class, rejected.get());
        assertTrue(claims.release(leases.getFirst(), ShelterSiteClaims.Release.CLEARED_AND_HANDED_OFF)
                .ok().toOptional().orElseThrow());
        assertTrue(claims.reserve(approved, SITE, REFUGE, schedule).isOk());
    }


    @Test
    void recoversCompleteSelectedSiteBatchWithoutReleasingUnfinishedCleanup() {
        var approved = approved();
        var schedule = schedule(approved);
        var first = new ShelterSiteClaims.RecoverySite(approved, SITE, REFUGE, schedule);
        var id = bind(approved, REFUGE, SITE, schedule).ok().toOptional().orElseThrow().identity();
        var otherWorld = new NamespacedId("minecraft", "the_nether");
        var other = new ShelterPlacementJournal.SavedPlan(new UUID(30, 1), approved.settlement(),
                new UUID(30, 2), approved.approval(), otherWorld, approved.requirements());
        var otherId = bind(other, REFUGE, SITE, schedule).ok().toOptional().orElseThrow().identity();
        var plain = new ShelterBuildSite.Schedule(List.of(), schedule.permanent(), List.of());
        var second = new ShelterSiteClaims.RecoverySite(other, SITE, REFUGE, plain);
        var recovered = ShelterSiteClaims.recover(List.of(id, otherId), List.of(second, first), List.of())
                .ok().toOptional().orElseThrow();
        assertEquals(2, recovered.leases().size());
        assertEquals(otherId, recovered.leases().getFirst().identity());
        assertEquals(id, recovered.leases().getLast().identity());
        assertTrue(recovered.domain().owns(recovered.leases().getLast(), WORLD, A.point()));
        assertEquals(ShelterSiteClaims.Failure.DUPLICATE_ORDER,
                recovered.domain().reserve(approved, SITE, REFUGE, plain).err().toOptional().orElseThrow());
        assertThrows(UnsupportedOperationException.class, () -> recovered.leases().clear());
        assertTrue(ShelterSiteClaims.recover(List.of(), List.of(), List.of()).ok()
                .toOptional().orElseThrow().leases().isEmpty());

        for (var inventory : List.of(List.of(id), List.of(id, id),
                List.of(id, new Identity(otherId.order(), otherId.settlement(), otherId.worker(),
                        new Revision(9), otherWorld)))) {
            assertEquals(ShelterSiteClaims.Failure.INCOMPLETE_RECOVERY,
                    ShelterSiteClaims.recover(inventory, List.of(first, second), List.of())
                            .err().toOptional().orElseThrow());
        }
        var colliding = new ShelterPlacementJournal.SavedPlan(other.order(), other.settlement(),
                other.worker(), other.approval(), WORLD, other.requirements());
        var collisionId = bind(colliding, REFUGE, SITE, schedule).ok().toOptional().orElseThrow().identity();
        var collision = new ShelterSiteClaims.RecoverySite(colliding, SITE, REFUGE, schedule);
        assertEquals(ShelterSiteClaims.Failure.OVERLAP,
                ShelterSiteClaims.recover(List.of(id, collisionId), List.of(first, collision), List.of())
                        .err().toOptional().orElseThrow());
        var malformed = new ShelterSiteClaims.RecoverySite(other, SITE, REFUGE,
                new ShelterBuildSite.Schedule(List.of(), List.of(), List.of()));
        assertEquals(ShelterSiteClaims.Failure.INVALID_SCHEDULE,
                ShelterSiteClaims.recover(List.of(id, otherId), List.of(first, malformed), List.of())
                        .err().toOptional().orElseThrow());
        assertEquals(ShelterSiteClaims.Failure.CAPACITY,
                ShelterSiteClaims.recover(java.util.Collections.nCopies(ShelterSiteClaims.CAPACITY + 1, id),
                        List.of(), List.of()).err().toOptional().orElseThrow());
        assertEquals(ShelterSiteClaims.Failure.CAPACITY,
                ShelterSiteClaims.recover(List.of(), java.util.Collections.nCopies(ShelterSiteClaims.CAPACITY + 1, first),
                        List.of()).err().toOptional().orElseThrow());
    }

    @Test
    void refusesRecoveryOverCompletedFootprintsAndRepairsSiteAdmissionCoverage() {
        var approved = approved();
        var schedule = schedule(approved);
        var first = new ShelterSiteClaims.RecoverySite(approved, SITE, REFUGE, schedule);
        var id = bind(approved, REFUGE, SITE, schedule).ok().toOptional().orElseThrow().identity();
        var elsewhere = new Cuboid(new BlockPoint(50, 64, 50), new BlockPoint(54, 68, 54));
        var distant = new ShelterWorkReservations.CompletedFootprint(new UUID(40, 1), WORLD, elsewhere);
        var nearby = new ShelterWorkReservations.CompletedFootprint(new UUID(40, 2), WORLD, PLOT);
        var reused = new ShelterWorkReservations.CompletedFootprint(approved.order(), WORLD, elsewhere);
        var otherWorld = new NamespacedId("minecraft", "the_nether");
        var parallel = new ShelterWorkReservations.CompletedFootprint(new UUID(40, 3), otherWorld, PLOT);
        var overlap = new ShelterWorkReservations.CompletedFootprint(new UUID(40, 4), WORLD, elsewhere);
        for (var catalog : List.of(List.of(nearby), List.of(reused), List.of(distant, distant),
                List.of(distant, overlap))) {
            assertEquals(ShelterSiteClaims.Failure.COMPLETED_CONFLICT,
                    ShelterSiteClaims.recover(List.of(id), List.of(first), catalog).err().toOptional().orElseThrow());
        }
        assertTrue(ShelterSiteClaims.recover(List.of(id), List.of(first), List.of(distant, parallel)).isOk());
        var nonoverlapping = new ShelterWorkReservations.CompletedFootprint(new UUID(40, 5), WORLD,
                new Cuboid(new BlockPoint(60, 64, 60), new BlockPoint(64, 68, 64)));
        assertTrue(ShelterSiteClaims.recover(List.of(id), List.of(first), List.of(distant, nonoverlapping)).isOk());
        assertEquals(ShelterSiteClaims.Failure.CAPACITY,
                ShelterSiteClaims.recover(List.of(), List.of(),
                        java.util.Collections.nCopies(ShelterSiteClaims.CAPACITY + 1, distant))
                        .err().toOptional().orElseThrow());

        var claim = new ShelterSiteClaims();
        var lease = claim.reserve(approved, SITE, REFUGE, schedule).ok().toOptional().orElseThrow();
        assertTrue(claim.owns(lease, WORLD, SITE.min()));
        assertTrue(claim.owns(lease, WORLD, SITE.max()));
    }


    @Test
    void scaffoldAndPermanentCostsCompeteInOneStockDomain() {
        var approved = approved();
        var order = bind(approved, REFUGE, SITE, schedule(approved)).ok().toOptional().orElseThrow();
        int permanent = approved.requirements().demand().getFirst().count();
        var cost = new PlacementMaterialDemand.Cost(COBBLE, 2);
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertTrue(work.reserve(approved.order(), approved.settlement(), approved.worker(), approved.approval(),
                    WORLD, approved.requirements(), item -> some(permanent + 4)).isOk());
            assertTrue(work.reserveScaffoldStock(approved, order, cost, item -> some(permanent + 3)).isErr());
            assertEquals(permanent, work.reserved(COBBLE));
            var lease = work.reserveScaffoldStock(approved, order, cost, item -> some(permanent + 4))
                    .ok().toOptional().orElseThrow();
            assertEquals(permanent + 4, work.reserved(COBBLE));
            assertTrue(work.reserveScaffoldStock(approved, order, cost, item -> fail("duplicate")).isErr());
            assertTrue(work.replenishScaffoldStock(lease, item -> fail("full allowance")).isErr());
            var start = new Checkpoint(order.identity(), new Progress(0, false, 0), 0);
            var prepared = order.prepare(start, point -> Observation.ABSENT).ok().toOptional().orElseThrow();
            assertEquals(ShelterWorkReservations.Admission.SCAFFOLD_NO_EFFECT,
                    work.spendScaffoldStock(lease, start, prepared, (action, debit, next) ->
                            ShelterConstructionOrder.Outcome.BLOCKED).err().toOptional().orElseThrow());
            assertEquals(permanent + 4, work.reserved(COBBLE));
            var one = work.spendScaffoldStock(lease, start, prepared, (action, debit, next) -> {
                assertEquals(A, action);
                assertEquals(cost, debit);
                assertEquals(new Progress(1, false, 0), next.progress());
                assertEquals(ShelterWorkReservations.Admission.BUSY,
                        work.replenishScaffoldStock(lease, item -> fail("reentrant")).err().toOptional().orElseThrow());
                return ShelterConstructionOrder.Outcome.COMMITTED;
            }).ok().toOptional().orElseThrow();
            assertEquals(permanent + 2, work.reserved(COBBLE));
            assertTrue(work.spendScaffoldStock(lease, start, prepared, (a, c, n) -> fail("replay")).isErr());
            assertTrue(work.replenishScaffoldStock(lease, item -> some(permanent + 2)).isErr());
            assertTrue(work.replenishScaffoldStock(lease, item -> some(permanent + 4)).isOk());
            assertEquals(permanent + 4, work.reserved(COBBLE));
            var repair = order.prepare(one, point -> Observation.ABSENT).ok().toOptional().orElseThrow();
            assertEquals(Kind.REPAIR, repair.decision().kind());
            assertTrue(work.releaseScaffoldStock(lease, ShelterSiteClaims.Release.UNVERIFIED).isErr());
            assertTrue(work.spendScaffoldStock(lease, one, repair, (a, c, n) ->
                    ShelterConstructionOrder.Outcome.COMMITTED).isOk());
            assertEquals(permanent + 2, work.reserved(COBBLE));
            assertTrue(work.releaseScaffoldStock(lease, ShelterSiteClaims.Release.CLEARED_AND_HANDED_OFF).isOk());
            assertEquals(permanent, work.reserved(COBBLE));
            assertTrue(work.releaseScaffoldStock(lease, ShelterSiteClaims.Release.CLEARED_AND_HANDED_OFF).isErr());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void scaffoldStockRejectsInvalidReadsForeignProposalsAndExhaustedRepairAllowance() {
        var approved = approved();
        var schedule = schedule(approved);
        var order = bind(approved, REFUGE, SITE, schedule).ok().toOptional().orElseThrow();
        var foreignOrder = bind(approved, REFUGE, SITE, schedule).ok().toOptional().orElseThrow();
        var wrongPlan = new ShelterPlacementJournal.SavedPlan(new UUID(91, 1), approved.settlement(),
                approved.worker(), approved.approval(), WORLD, approved.requirements());
        var timber = new NamespacedId("minecraft", "oak_planks");
        var cost = new PlacementMaterialDemand.Cost(timber, 2);
        int permanent = approved.requirements().demand().getFirst().count();
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
            try (var work = ShelterWorkReservations.open(budget, backend).ok().toOptional().orElseThrow()) {
                assertEquals(ShelterWorkReservations.Admission.UNKNOWN_ORDER,
                        work.reserveScaffoldStock(approved, order, cost, item -> fail("unknown order"))
                                .err().toOptional().orElseThrow());
                assertEquals(ShelterWorkReservations.Admission.INVALID_SCAFFOLD,
                        work.reserveScaffoldStock(wrongPlan, order, cost, item -> fail("foreign identity"))
                                .err().toOptional().orElseThrow());
                assertTrue(work.reserve(approved.order(), approved.settlement(), approved.worker(), approved.approval(),
                        WORLD, approved.requirements(), item -> some(permanent)).isOk());
                assertEquals(new ShelterWorkReservations.StockRejected(new PlacementMaterialAvailability.InvalidStock(timber)),
                        work.reserveScaffoldStock(approved, order, cost, item -> some(-1)).err().toOptional().orElseThrow());
                assertEquals(new ShelterWorkReservations.StockRejected(new PlacementMaterialAvailability.Unavailable(timber)),
                        work.reserveScaffoldStock(approved, order, cost,
                                item -> io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none())
                                .err().toOptional().orElseThrow());
                assertEquals(0, work.reserved(timber));
                var lease = work.reserveScaffoldStock(approved, order, cost, item -> {
                    assertEquals(timber, item);
                    assertEquals(ShelterWorkReservations.Admission.BUSY,
                            work.reserveScaffoldStock(approved, order, cost, nested -> fail("nested reserve"))
                                    .err().toOptional().orElseThrow());
                    return some(4);
                }).ok().toOptional().orElseThrow();
                assertEquals(4, work.reserved(timber));
                assertEquals(permanent, work.reserved(COBBLE));
                var before = new Checkpoint(order.identity(), new Progress(0, false, 0), 0);
                var foreign = foreignOrder.prepare(before, point -> Observation.ABSENT).ok().toOptional().orElseThrow();
                assertEquals(ShelterWorkReservations.Admission.STALE_PREVIEW,
                        work.spendScaffoldStock(lease, before, foreign, (a, c, n) -> fail("foreign proposal"))
                                .err().toOptional().orElseThrow());
                var first = order.prepare(before, point -> Observation.ABSENT).ok().toOptional().orElseThrow();
                var one = work.spendScaffoldStock(lease, before, first, (a, c, n) -> {
                    assertEquals(ShelterWorkReservations.Admission.BUSY,
                            work.spendScaffoldStock(lease, before, first, (x, y, z) -> fail("nested spend"))
                                    .err().toOptional().orElseThrow());
                    assertEquals(ShelterWorkReservations.Admission.BUSY,
                            work.releaseScaffoldStock(lease, ShelterSiteClaims.Release.CLEARED_AND_HANDED_OFF)
                                    .err().toOptional().orElseThrow());
                    return ShelterConstructionOrder.Outcome.COMMITTED;
                }).ok().toOptional().orElseThrow();
                assertEquals(2, work.reserved(timber));
                var second = order.prepare(one, point -> point.equals(A.point()) ? Observation.OWNED : Observation.ABSENT)
                        .ok().toOptional().orElseThrow();
                var two = work.spendScaffoldStock(lease, one, second, (a, c, n) -> ShelterConstructionOrder.Outcome.COMMITTED)
                        .ok().toOptional().orElseThrow();
                assertEquals(0, work.reserved(timber));
                var build = order.prepare(two, point -> Observation.OWNED).ok().toOptional().orElseThrow();
                assertEquals(ShelterWorkReservations.Admission.INVALID_SCAFFOLD,
                        work.spendScaffoldStock(lease, two, build, (a, c, n) -> fail("not an install"))
                                .err().toOptional().orElseThrow());
                var repair = order.prepare(two, point -> Observation.ABSENT).ok().toOptional().orElseThrow();
                assertEquals(new ShelterWorkReservations.Shortage(new PlacementMaterialAvailability.Line(timber, 2, 0, 2)),
                        work.spendScaffoldStock(lease, two, repair, (a, c, n) -> fail("no allowance"))
                                .err().toOptional().orElseThrow());
                assertEquals(0, work.reserved(timber));
                assertEquals(permanent, work.reserved(COBBLE));
                assertTrue(work.replenishScaffoldStock(lease, item -> some(2)).isOk());
                var repaired = work.spendScaffoldStock(lease, two, repair, (a, c, n) -> ShelterConstructionOrder.Outcome.COMMITTED)
                        .ok().toOptional().orElseThrow();
                assertEquals(two.progress(), repaired.progress());
                assertEquals(two.serial() + 1, repaired.serial());
                assertTrue(work.releaseScaffoldStock(lease, ShelterSiteClaims.Release.CLEARED_AND_HANDED_OFF).isOk());
                assertEquals(ShelterWorkReservations.Admission.STALE_PREVIEW,
                        work.replenishScaffoldStock(lease, item -> fail("released lease")).err().toOptional().orElseThrow());
                assertEquals(ShelterWorkReservations.Admission.STALE_PREVIEW,
                        work.spendScaffoldStock(lease, two, repair, (a, c, n) -> fail("released lease"))
                                .err().toOptional().orElseThrow());
                assertEquals(ShelterWorkReservations.Admission.STALE_PREVIEW,
                        work.scaffoldOrder(lease).err().toOptional().orElseThrow());
                assertEquals(permanent, work.reserved(COBBLE));
                assertEquals(0, work.reserved(timber));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void uncertainScaffoldSpendKeepsStockQuarantined() {
        var approved = approved();
        var order = bind(approved, REFUGE, SITE, schedule(approved)).ok().toOptional().orElseThrow();
        var cost = new PlacementMaterialDemand.Cost(COBBLE, 1);
        for (boolean throwsFailure : List.of(false, true)) {
            var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
            try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
                assertTrue(work.reserve(approved.order(), approved.settlement(), approved.worker(), approved.approval(),
                        WORLD, approved.requirements(), item -> some(1000)).isOk());
                var lease = work.reserveScaffoldStock(approved, order, cost, item -> some(1000))
                        .ok().toOptional().orElseThrow();
                int before = work.reserved(COBBLE);
                var start = new Checkpoint(order.identity(), new Progress(0, false, 0), 0);
                var prepared = order.prepare(start, p -> Observation.ABSENT).ok().toOptional().orElseThrow();
                if (throwsFailure) {
                    assertThrows(IllegalStateException.class, () -> work.spendScaffoldStock(lease, start, prepared,
                            (a, c, n) -> { throw new IllegalStateException("unknown native effect"); }));
                } else {
                    assertEquals(ShelterWorkReservations.Admission.UNCERTAIN, work.spendScaffoldStock(lease,
                            start, prepared, (a, c, n) -> ShelterConstructionOrder.Outcome.UNCERTAIN)
                            .err().toOptional().orElseThrow());
                }
                assertEquals(before, work.reserved(COBBLE));
                assertEquals(ShelterWorkReservations.Admission.UNCERTAIN,
                        work.releaseScaffoldStock(lease, ShelterSiteClaims.Release.CLEARED_AND_HANDED_OFF)
                                .err().toOptional().orElseThrow());
                assertEquals(ShelterWorkReservations.Admission.UNCERTAIN,
                        work.replenishScaffoldStock(lease, item -> fail("quarantined")).err().toOptional().orElseThrow());
                assertEquals(ShelterWorkReservations.Admission.UNCERTAIN,
                        work.spendScaffoldStock(lease, start, prepared, (a, c, n) -> fail("quarantined"))
                                .err().toOptional().orElseThrow());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }


    @Test
    void combinedSiteAdmissionPublishesOnlyAfterWholeStockAndSiteChecks() {
        var approved = approved();
        var schedule = schedule(approved);
        var cost = new PlacementMaterialDemand.Cost(COBBLE, 2);
        int permanent = approved.requirements().demand().getFirst().count();
        var sites = new ShelterSiteClaims();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            var reads = new java.util.concurrent.atomic.AtomicInteger();
            var shortStock = work.reserveSiteOrder(sites, approved, SITE, REFUGE, schedule, some(cost), item -> {
                assertEquals(COBBLE, item);
                reads.incrementAndGet();
                assertEquals(0, work.reserved(COBBLE));
                assertTrue(work.progress(approved.order()).isNone());
                return some(permanent + 3);
            });
            assertEquals(new ShelterWorkReservations.Shortage(new PlacementMaterialAvailability.Line(
                    COBBLE, permanent + 4, permanent + 3, 1)), shortStock.err().toOptional().orElseThrow());
            assertEquals(1, reads.get());
            assertEquals(0, work.reserved(COBBLE));
            var blocker = sites.reserve(approved, SITE, REFUGE, schedule).ok().toOptional().orElseThrow();
            assertEquals(new ShelterWorkReservations.SiteRejected(ShelterSiteClaims.Failure.DUPLICATE_ORDER),
                    work.reserveSiteOrder(sites, approved, SITE, REFUGE, schedule, some(cost),
                            item -> some(permanent + 4)).err().toOptional().orElseThrow());
            assertTrue(work.progress(approved.order()).isNone());
            assertEquals(0, work.reserved(COBBLE));
            assertTrue(sites.release(blocker, ShelterSiteClaims.Release.CLEARED_AND_HANDED_OFF).isOk());

            reads.set(0);
            var admitted = work.reserveSiteOrder(sites, approved, SITE, REFUGE, schedule, some(cost), item -> {
                reads.incrementAndGet();
                assertEquals(ShelterWorkReservations.Admission.BUSY,
                        work.reserveSiteOrder(sites, approved, SITE, REFUGE, schedule, some(cost),
                                ignored -> fail("nested stock read")).err().toOptional().orElseThrow());
                return some(permanent + 4);
            }).ok().toOptional().orElseThrow();
            assertEquals(1, reads.get());
            assertEquals(permanent + 4, work.reserved(COBBLE));
            assertEquals(0, admitted.permanent().verifiedCells());
            assertTrue(sites.owns(admitted.site(), WORLD, A.point()));
            var lease = admitted.scaffold().toOptional().orElseThrow();
            var order = work.scaffoldOrder(lease).ok().toOptional().orElseThrow();
            var start = new Checkpoint(order.identity(), new Progress(0, false, 0), 0);
            var action = order.prepare(start, p -> Observation.ABSENT).ok().toOptional().orElseThrow();
            assertTrue(work.spendScaffoldStock(lease, start, action, (a, c, n) ->
                    ShelterConstructionOrder.Outcome.COMMITTED).isOk());
            assertEquals(permanent + 2, work.reserved(COBBLE));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void combinedSiteAdmissionSupportsOrdinaryOrdersAndLeavesNoClaimOnUnknownStock() {
        var approved = approved();
        var schedule = schedule(approved);
        var plain = new ShelterBuildSite.Schedule(List.of(), schedule.permanent(), List.of());
        var cost = new PlacementMaterialDemand.Cost(COBBLE, 1);
        var sites = new ShelterSiteClaims();
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        try (var work = ShelterWorkReservations.open(budget, MemoryBackend.HEAP).ok().toOptional().orElseThrow()) {
            assertEquals(ShelterWorkReservations.Admission.INVALID_SCAFFOLD,
                    work.reserveSiteOrder(sites, approved, SITE, REFUGE, schedule,
                            io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none(),
                            item -> fail("missing scaffold cost")).err().toOptional().orElseThrow());
            assertEquals(ShelterWorkReservations.Admission.INVALID_SCAFFOLD,
                    work.reserveSiteOrder(sites, approved, SITE, REFUGE, plain, some(cost),
                            item -> fail("unexpected scaffold cost")).err().toOptional().orElseThrow());
            assertTrue(work.reserveSiteOrder(sites, approved, SITE, REFUGE, plain,
                    io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none(),
                    item -> io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none()).isErr());
            assertThrows(IllegalStateException.class, () -> work.reserveSiteOrder(sites, approved, SITE,
                    REFUGE, plain, io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none(),
                    item -> { throw new IllegalStateException("stock unavailable"); }));
            assertEquals(0, work.reserved(COBBLE));
            var admitted = work.reserveSiteOrder(sites, approved, SITE, REFUGE, plain,
                    io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none(), item -> some(1000))
                    .ok().toOptional().orElseThrow();
            assertTrue(admitted.scaffold().isNone());
            assertEquals(approved.requirements().demand().getFirst().count(), work.reserved(COBBLE));
            assertEquals(ShelterWorkReservations.Admission.DUPLICATE_ORDER,
                    work.reserveSiteOrder(sites, approved, SITE, REFUGE, plain,
                            io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none(),
                            item -> fail("duplicate")).err().toOptional().orElseThrow());
        }
        assertEquals(0, budget.reservedBytes());
    }


    @Test
    void siteMustContainEveryAuthoredStanceEvenWhenTheScheduleIsOtherwiseValid() throws IOException {
        var approved = approved();
        var schedule = schedule(approved);
        var altered = new ArrayList<>(schedule.permanent());
        var plan = approved.requirements().plan();
        for (int i = 0; i < altered.size(); i++) {
            var cell = plan.cellAt(altered.get(i).cellIndex()).point();
            if (cell.x() != PLOT.min().x()) continue;
            altered.set(i, new ShelterBuildPlan.Placement(altered.get(i).cellIndex(),
                    new BlockPoint(SITE.min().x(), cell.y(), cell.z())));
            break;
        }
        ShelterPlacementJournal.validateSchedule(approved,
                new ShelterPlacementJournal.SavedSchedule(REFUGE, altered));
        var smaller = new Cuboid(new BlockPoint(7, SITE.min().y(), SITE.min().z()), SITE.max());
        var claims = new ShelterSiteClaims();
        var plain = new ShelterBuildSite.Schedule(List.of(), altered, List.of());
        assertEquals(ShelterSiteClaims.Failure.INVALID_SITE,
                claims.reserve(approved, smaller, REFUGE, plain).err().toOptional().orElseThrow());
        var lease = claims.reserve(approved, SITE, REFUGE, plain).ok().toOptional().orElseThrow();
        assertTrue(claims.owns(lease, WORLD, SITE.min()));
        assertTrue(claims.release(lease, ShelterSiteClaims.Release.CLEARED_AND_HANDED_OFF).isOk());
    }


    @Test
    void recoveredCompletedCatalogProtectsLaterSiteAdmissionsAndIsDetachedFromCaller() {
        var approved = approved();
        var schedule = schedule(approved);
        var otherWorld = new NamespacedId("minecraft", "the_nether");
        // The completed structure touches only the outer grid, not the blueprint.
        var edge = new Cuboid(SITE.min(), SITE.min());
        assertFalse(edge.intersects(approved.requirements().plan().bounds()));
        var completed = new ShelterWorkReservations.CompletedFootprint(new UUID(40, 1), WORLD, edge);
        var catalog = new ArrayList<>(List.of(completed));
        var domain = ShelterSiteClaims.recover(List.of(), List.of(), catalog)
                .ok().toOptional().orElseThrow().domain();
        catalog.clear();
        assertEquals(ShelterSiteClaims.Failure.COMPLETED_CONFLICT,
                domain.reserve(approved, SITE, REFUGE, schedule).err().toOptional().orElseThrow());
        var reused = new ShelterPlacementJournal.SavedPlan(completed.order(), approved.settlement(),
                approved.worker(), approved.approval(), otherWorld, approved.requirements());
        assertEquals(ShelterSiteClaims.Failure.COMPLETED_CONFLICT,
                domain.reserve(reused, SITE, REFUGE, schedule).err().toOptional().orElseThrow());

        var independent = new ShelterPlacementJournal.SavedPlan(approved.order(), approved.settlement(),
                approved.worker(), approved.approval(), otherWorld, approved.requirements());
        var lease = domain.reserve(independent, SITE, REFUGE, schedule).ok().toOptional().orElseThrow();
        assertTrue(domain.owns(lease, otherWorld, REFUGE));
        assertTrue(domain.release(lease, ShelterSiteClaims.Release.CLEARED_AND_HANDED_OFF).isOk());
        assertEquals(ShelterSiteClaims.Failure.COMPLETED_CONFLICT,
                domain.reserve(approved, SITE, REFUGE, schedule).err().toOptional().orElseThrow());
    }

    @Test
    void completedFootprintDoesNotConsumeWorkerOrActiveSiteCapacityAfterRestore() {
        var approved = approved();
        var schedule = schedule(approved);
        var distant = new Cuboid(new BlockPoint(50, 64, 50), new BlockPoint(54, 68, 54));
        var catalog = new ArrayList<ShelterWorkReservations.CompletedFootprint>();
        for (int i = 0; i < ShelterSiteClaims.CAPACITY; i++) {
            catalog.add(new ShelterWorkReservations.CompletedFootprint(new UUID(50, i),
                    new NamespacedId("livingrealms", "completed_" + i), distant));
        }
        var domain = ShelterSiteClaims.recover(List.of(), List.of(), catalog)
                .ok().toOptional().orElseThrow().domain();
        var leases = new ArrayList<ShelterSiteClaims.Lease>();
        for (int i = 0; i < ShelterSiteClaims.CAPACITY; i++) {
            var next = new ShelterPlacementJournal.SavedPlan(new UUID(60, i), approved.settlement(),
                    new UUID(70, i), approved.approval(),
                    new NamespacedId("livingrealms", "active_" + i), approved.requirements());
            leases.add(domain.reserve(next, SITE, REFUGE, schedule).ok().toOptional().orElseThrow());
        }
        assertEquals(ShelterSiteClaims.Failure.CAPACITY,
                domain.reserve(approved, SITE, REFUGE, schedule).err().toOptional().orElseThrow());
        for (var lease : leases) {
            assertTrue(domain.release(lease, ShelterSiteClaims.Release.CLEARED_AND_HANDED_OFF).isOk());
        }
        assertTrue(domain.reserve(approved, SITE, REFUGE, schedule).isOk());
    }
}
