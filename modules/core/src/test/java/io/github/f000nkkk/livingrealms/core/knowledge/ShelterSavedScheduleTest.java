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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
        var shape = ShelterPlan.create(ORIGIN, 5, 5, 3, PLOT).ok().toOptional().orElseThrow();
        var preference = new MaterializedShelter.Preference(STONE, Set.of());
        var model = MaterializedShelter.create(shape, preference, preference, preference,
                List.of(new ConstructionPalette.Candidate(COBBLE, STONE, Set.of(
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
        altered = intact.clone();
        ByteBuffer.wrap(altered).putInt(8 + 32 + 12, 1_000_000);
        var crc = new CRC32C();
        crc.update(altered, 0, altered.length - Integer.BYTES);
        ByteBuffer.wrap(altered).putInt(altered.length - Integer.BYTES, (int) crc.getValue());
        Files.write(path, altered);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadSchedule(path, archive, selected));
        Files.write(path, new byte[ShelterPlacementJournal.MAX_SCHEDULE_BYTES + 1]);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.loadSchedule(path, archive, selected));
    }
}
