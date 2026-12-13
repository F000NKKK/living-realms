package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.UUID;

import com.mojang.serialization.JsonOps;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.Settlement;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSchoolPolicy;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftStudyAreasTest {
    private static final UUID ID = new UUID(0, 1), OWNER = new UUID(0, 2);
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final Cuboid TERRITORY = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(31, 31, 31));
    private static final BlockPoint ANCHOR = new BlockPoint(1, 1, 1);
    private static final Cuboid AREA = new Cuboid(new BlockPoint(2, 2, 2), new BlockPoint(7, 7, 7));
    private static final Settlement HOME = new Settlement(ID, OWNER, WORLD, TERRITORY, new Revision(1));

    @Test
    void roundTripRetainsDesignationButChecksLiveOwnershipAndGeometry() {
        var registry = new MinecraftStudyAreas();
        assertTrue(registry.entry(ID).isNone());
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, registry.assign(HOME, ANCHOR, AREA));
        var entry = registry.entry(ID).toOptional().orElseThrow();
        assertEquals(MinecraftStudyAreas.Change.SAME, registry.assign(HOME, ANCHOR, AREA));
        assertSame(entry, registry.entry(ID).toOptional().orElseThrow());
        var encoded = MinecraftStudyAreas.CODEC.encodeStart(JsonOps.INSTANCE, registry).getOrThrow();
        var restored = MinecraftStudyAreas.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        var saved = restored.entry(ID).toOptional().orElseThrow();
        assertEquals(entry, saved);
        assertEquals(AREA, saved.bounds());
        assertTrue(saved.matches(HOME, ANCHOR));
        assertTrue(saved.matches(new Settlement(ID, OWNER, WORLD, TERRITORY, new Revision(2)), ANCHOR));
        assertFalse(saved.matches(HOME, new BlockPoint(2, 1, 1)));
        var wrongOwner = new Settlement(ID, new UUID(0, 3), WORLD, TERRITORY, new Revision(1));
        assertFalse(saved.matches(wrongOwner, ANCHOR));
        assertFalse(restored.clear(wrongOwner));
        assertFalse(saved.matches(new Settlement(ID, OWNER, new NamespacedId("minecraft", "the_nether"),
                TERRITORY, new Revision(1)), ANCHOR));
        var smaller = new Settlement(ID, OWNER, WORLD, new Cuboid(ANCHOR, new BlockPoint(5, 5, 5)), new Revision(2));
        assertFalse(saved.matches(smaller, ANCHOR));
        assertTrue(restored.clear(smaller));
        assertFalse(restored.clear(smaller));
        var cleared = MinecraftStudyAreas.CODEC.encodeStart(JsonOps.INSTANCE, restored).getOrThrow();
        assertTrue(MinecraftStudyAreas.CODEC.parse(JsonOps.INSTANCE, cleared).getOrThrow().entry(ID).isNone());
    }

    @Test
    void policyPersistsAndOnlyCurrentOwnerCanChangeIt() {
        var registry = new MinecraftStudyAreas();
        var policy = new CitizenSchoolPolicy("miner", 1000, 9000);
        assertEquals(MinecraftStudyAreas.Change.REFUSED, registry.configure(HOME, ANCHOR, policy));
        registry.assign(HOME, ANCHOR, AREA);
        var original = registry.entry(ID).toOptional().orElseThrow();
        assertEquals(CitizenSchoolPolicy.DEFAULT, original.policy());
        var wrongOwner = new Settlement(ID, new UUID(0, 3), WORLD, TERRITORY, new Revision(1));
        assertEquals(MinecraftStudyAreas.Change.REFUSED, registry.configure(wrongOwner, ANCHOR, policy));
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, registry.configure(HOME, ANCHOR, policy));
        var configured = registry.entry(ID).toOptional().orElseThrow();
        assertNotSame(original, configured);
        assertEquals(MinecraftStudyAreas.Change.SAME, registry.configure(HOME, ANCHOR, policy));
        assertEquals(MinecraftStudyAreas.Change.SAME, registry.assign(HOME, ANCHOR, AREA));
        assertSame(configured, registry.entry(ID).toOptional().orElseThrow());
        var encoded = MinecraftStudyAreas.CODEC.encodeStart(JsonOps.INSTANCE, registry).getOrThrow().getAsJsonObject();
        assertEquals(policy, MinecraftStudyAreas.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow()
                .entry(ID).toOptional().orElseThrow().policy());
        var row = encoded.getAsJsonArray("areas").get(0).getAsJsonObject();
        row.getAsJsonObject("policy").addProperty("subject", "unknown");
        assertTrue(MinecraftStudyAreas.CODEC.parse(JsonOps.INSTANCE, encoded).error().isPresent());
        row.remove("policy");
        assertEquals(CitizenSchoolPolicy.DEFAULT, MinecraftStudyAreas.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow()
                .entry(ID).toOptional().orElseThrow().policy());
    }

    @Test
    void teacherAssignmentPersistsAndCannotBeSharedBetweenSchools() {
        var registry = new MinecraftStudyAreas();
        var teacher = java.util.Optional.of(new UUID(0, 50));
        var second = new Settlement(new UUID(0, 99), OWNER, WORLD, TERRITORY, new Revision(1));
        assertEquals(MinecraftStudyAreas.Change.REFUSED, registry.assignTeacher(HOME, ANCHOR, teacher));
        registry.assign(HOME, ANCHOR, AREA);
        registry.assign(second, ANCHOR, AREA);
        var original = registry.entry(ID).toOptional().orElseThrow();
        assertTrue(original.allowsTeacher(new UUID(0, 51)));
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, registry.assignTeacher(HOME, ANCHOR, teacher));
        var assigned = registry.entry(ID).toOptional().orElseThrow();
        assertNotSame(original, assigned);
        assertTrue(assigned.allowsTeacher(teacher.orElseThrow()));
        assertFalse(assigned.allowsTeacher(new UUID(0, 51)));
        assertEquals(MinecraftStudyAreas.Change.SAME, registry.assignTeacher(HOME, ANCHOR, teacher));
        assertEquals(MinecraftStudyAreas.Change.REFUSED, registry.assignTeacher(second, ANCHOR, teacher));
        var wrongOwner = new Settlement(ID, new UUID(0, 3), WORLD, TERRITORY, new Revision(1));
        assertEquals(MinecraftStudyAreas.Change.REFUSED,
                registry.assignTeacher(wrongOwner, ANCHOR, java.util.Optional.empty()));
        assertEquals(MinecraftStudyAreas.Change.SAME, registry.assign(HOME, ANCHOR, AREA));
        assertSame(assigned, registry.entry(ID).toOptional().orElseThrow());
        registry.configure(HOME, ANCHOR, new CitizenSchoolPolicy("miner", 100, 200));
        var encoded = MinecraftStudyAreas.CODEC.encodeStart(JsonOps.INSTANCE, registry).getOrThrow().getAsJsonObject();
        var restored = MinecraftStudyAreas.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assertEquals(teacher, restored.entry(ID).toOptional().orElseThrow().teacher());
        var rows = encoded.getAsJsonArray("areas");
        rows.get(1).getAsJsonObject().add("teacher", rows.get(0).getAsJsonObject().get("teacher").deepCopy());
        assertTrue(MinecraftStudyAreas.CODEC.parse(JsonOps.INSTANCE, encoded).error().isPresent());
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED,
                restored.assignTeacher(HOME, ANCHOR, java.util.Optional.empty()));
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, restored.assignTeacher(second, ANCHOR, teacher));
        assertTrue(restored.entry(ID).toOptional().orElseThrow().teacher().isEmpty());
    }

    @Test
    void explicitRosterPersistsAndDistinguishesEmptyFromOpenEnrollment() {
        var registry = new MinecraftStudyAreas();
        var pupil = new UUID(0, 60);
        var second = new Settlement(new UUID(0, 99), OWNER, WORLD, TERRITORY, new Revision(1));
        assertEquals(MinecraftStudyAreas.Change.REFUSED, registry.changeRoster(HOME, ANCHOR, pupil, true));
        registry.assign(HOME, ANCHOR, AREA);
        registry.assign(second, ANCHOR, AREA);
        var original = registry.entry(ID).toOptional().orElseThrow();
        assertTrue(original.allowsLearner(pupil));
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, registry.changeRoster(HOME, ANCHOR, pupil, true));
        var enrolled = registry.entry(ID).toOptional().orElseThrow();
        assertNotSame(original, enrolled);
        assertTrue(enrolled.allowsLearner(pupil));
        assertFalse(enrolled.allowsLearner(new UUID(0, 61)));
        assertEquals(MinecraftStudyAreas.Change.SAME, registry.changeRoster(HOME, ANCHOR, pupil, true));
        assertSame(enrolled, registry.entry(ID).toOptional().orElseThrow());
        assertEquals(MinecraftStudyAreas.Change.REFUSED, registry.changeRoster(second, ANCHOR, pupil, true));
        assertEquals(MinecraftStudyAreas.Change.REFUSED,
                registry.assignTeacher(second, ANCHOR, java.util.Optional.of(pupil)));
        var teacher = new UUID(0, 70);
        registry.assignTeacher(second, ANCHOR, java.util.Optional.of(teacher));
        assertEquals(MinecraftStudyAreas.Change.REFUSED, registry.changeRoster(HOME, ANCHOR, teacher, true));
        var encoded = MinecraftStudyAreas.CODEC.encodeStart(JsonOps.INSTANCE, registry).getOrThrow().getAsJsonObject();
        var restored = MinecraftStudyAreas.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assertEquals(java.util.Optional.of(java.util.List.of(pupil)),
                restored.entry(ID).toOptional().orElseThrow().roster());
        var rows = encoded.getAsJsonArray("areas");
        rows.get(1).getAsJsonObject().add("roster", rows.get(0).getAsJsonObject().get("roster").deepCopy());
        assertTrue(MinecraftStudyAreas.CODEC.parse(JsonOps.INSTANCE, encoded).error().isPresent());
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, restored.changeRoster(HOME, ANCHOR, pupil, false));
        assertFalse(restored.entry(ID).toOptional().orElseThrow().allowsLearner(pupil));
        var empty = MinecraftStudyAreas.CODEC.encodeStart(JsonOps.INSTANCE, restored).getOrThrow();
        assertFalse(MinecraftStudyAreas.CODEC.parse(JsonOps.INSTANCE, empty).getOrThrow()
                .entry(ID).toOptional().orElseThrow().allowsLearner(pupil));
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, restored.automaticRoster(HOME, ANCHOR));
        assertTrue(restored.entry(ID).toOptional().orElseThrow().allowsLearner(pupil));
        assertEquals(MinecraftStudyAreas.Change.SAME, restored.automaticRoster(HOME, ANCHOR));
    }

    @Test
    void rosterCapacityAndOwnershipAreEnforced() {
        var registry = new MinecraftStudyAreas();
        registry.assign(HOME, ANCHOR, AREA);
        for (int i = 0; i < MinecraftStudyAreas.ROSTER_CAPACITY; i++) {
            assertEquals(MinecraftStudyAreas.Change.ASSIGNED,
                    registry.changeRoster(HOME, ANCHOR, new UUID(0, 100 + i), true));
        }
        assertEquals(MinecraftStudyAreas.Change.REFUSED,
                registry.changeRoster(HOME, ANCHOR, new UUID(0, 999), true));
        var wrongOwner = new Settlement(ID, new UUID(0, 3), WORLD, TERRITORY, new Revision(1));
        assertEquals(MinecraftStudyAreas.Change.REFUSED, registry.automaticRoster(wrongOwner, ANCHOR));
        var roster = registry.entry(ID).toOptional().orElseThrow().roster().orElseThrow();
        assertThrows(UnsupportedOperationException.class, roster::clear);
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, registry.configure(HOME, ANCHOR,
                new CitizenSchoolPolicy("builder", 1, 100)));
        assertEquals(roster, registry.entry(ID).toOptional().orElseThrow().roster().orElseThrow());
    }

    @Test
    void managedEnrollmentPersistsAndPruningUsesExactCurrentEntry() {
        var registry = new MinecraftStudyAreas();
        var graduate = new UUID(0, 60);
        var retained = new UUID(0, 61);
        assertEquals(MinecraftStudyAreas.Change.REFUSED, registry.managedRoster(HOME, ANCHOR, true));
        registry.assign(HOME, ANCHOR, AREA);
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, registry.managedRoster(HOME, ANCHOR, true));
        var empty = registry.entry(ID).toOptional().orElseThrow();
        assertTrue(empty.autoEnroll());
        assertFalse(empty.allowsLearner(graduate));
        assertEquals(MinecraftStudyAreas.Change.SAME, registry.managedRoster(HOME, ANCHOR, true));
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, registry.changeRoster(HOME, ANCHOR, graduate, true));
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, registry.changeRoster(HOME, ANCHOR, retained, true));
        var current = registry.entry(ID).toOptional().orElseThrow();
        assertFalse(registry.pruneRoster(empty, ignored -> true));
        assertFalse(registry.pruneRoster(current, ignored -> false));
        assertTrue(registry.pruneRoster(current, graduate::equals));
        var pruned = registry.entry(ID).toOptional().orElseThrow();
        assertTrue(pruned.autoEnroll());
        assertFalse(pruned.allowsLearner(graduate));
        assertTrue(pruned.allowsLearner(retained));
        assertFalse(registry.pruneRoster(current, ignored -> true));
        assertEquals(java.util.List.of(pruned), registry.snapshot());
        assertThrows(UnsupportedOperationException.class, registry.snapshot()::clear);
        var encoded = MinecraftStudyAreas.CODEC.encodeStart(JsonOps.INSTANCE, registry).getOrThrow().getAsJsonObject();
        var restored = MinecraftStudyAreas.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assertTrue(restored.entry(ID).toOptional().orElseThrow().autoEnroll());
        assertEquals(pruned.roster(), restored.entry(ID).toOptional().orElseThrow().roster());
        var row = encoded.getAsJsonArray("areas").get(0).getAsJsonObject();
        row.remove("roster");
        assertTrue(MinecraftStudyAreas.CODEC.parse(JsonOps.INSTANCE, encoded).error().isPresent());
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, restored.managedRoster(HOME, ANCHOR, false));
        assertFalse(restored.entry(ID).toOptional().orElseThrow().autoEnroll());
        assertTrue(restored.entry(ID).toOptional().orElseThrow().allowsLearner(retained));
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, restored.automaticRoster(HOME, ANCHOR));
        assertTrue(restored.entry(ID).toOptional().orElseThrow().allowsLearner(graduate));
        assertFalse(restored.pruneRoster(restored.entry(ID).toOptional().orElseThrow(), ignored -> true));
    }

    @Test
    void newSchoolWorksWithAutomaticDefaultsWithoutOverwritingExistingSettings() {
        var registry = new MinecraftStudyAreas();
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, registry.register(HOME, ANCHOR, AREA));
        var school = registry.entry(ID).toOptional().orElseThrow();
        assertTrue(school.autoStaff());
        assertTrue(school.teacher().isEmpty());
        assertTrue(school.roster().isEmpty());
        assertFalse(school.autoEnroll());
        assertEquals(MinecraftStudyAreas.PLAYABLE_DEFAULT, school.policy());
        assertFalse(school.policy().openAt(999));
        assertTrue(school.policy().openAt(1000));
        assertFalse(school.policy().openAt(9000));
        assertEquals(MinecraftStudyAreas.Change.SAME, registry.register(HOME, ANCHOR, AREA));
        assertSame(school, registry.entry(ID).toOptional().orElseThrow());
        var custom = new CitizenSchoolPolicy("miner", 100, 200);
        registry.configure(HOME, ANCHOR, custom);
        registry.assignTeacher(HOME, ANCHOR, java.util.Optional.empty());
        var configured = registry.entry(ID).toOptional().orElseThrow();
        assertFalse(configured.autoStaff());
        assertEquals(MinecraftStudyAreas.Change.SAME, registry.register(HOME, ANCHOR, AREA));
        assertSame(configured, registry.entry(ID).toOptional().orElseThrow());
        assertEquals(custom, configured.policy());
        var legacy = new MinecraftStudyAreas();
        legacy.assign(HOME, ANCHOR, AREA);
        assertEquals(MinecraftStudyAreas.Change.SAME, legacy.register(HOME, ANCHOR, AREA));
        assertFalse(legacy.entry(ID).toOptional().orElseThrow().autoStaff());
    }

    @Test
    void managedStaffingPreservesTeacherAndRespectsDutyHours() {
        var registry = new MinecraftStudyAreas();
        var teacher = new UUID(0, 80);
        var replacement = new UUID(0, 81);
        var pupil = new UUID(0, 82);
        var second = new Settlement(new UUID(0, 99), OWNER, WORLD, TERRITORY, new Revision(1));
        assertEquals(MinecraftStudyAreas.Change.REFUSED, registry.managedStaff(HOME, ANCHOR));
        registry.assign(HOME, ANCHOR, AREA);
        registry.assign(second, ANCHOR, AREA);
        var original = registry.entry(ID).toOptional().orElseThrow();
        assertEquals(MinecraftStudyAreas.Change.REFUSED, registry.recruitTeacher(original, teacher));
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, registry.managedStaff(HOME, ANCHOR));
        var managed = registry.entry(ID).toOptional().orElseThrow();
        assertEquals(MinecraftStudyAreas.Change.REFUSED, registry.recruitTeacher(original, teacher));
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, registry.recruitTeacher(managed, teacher));
        assertEquals(MinecraftStudyAreas.Change.REFUSED, registry.assignTeacher(second, ANCHOR, java.util.Optional.of(teacher)));
        assertEquals(MinecraftStudyAreas.Change.SAME, registry.managedStaff(HOME, ANCHOR));
        registry.configure(HOME, ANCHOR, new CitizenSchoolPolicy("builder", 100, 200));
        assertTrue(registry.dutySchool(teacher, 99).isEmpty());
        assertTrue(registry.dutySchool(teacher, 100).isPresent());
        assertTrue(registry.dutySchool(teacher, 200).isEmpty());
        assertTrue(registry.dutySchool(teacher, 24100).isPresent());
        registry.managedRoster(HOME, ANCHOR, true);
        assertTrue(registry.dutySchool(teacher, 100).isEmpty());
        registry.changeRoster(HOME, ANCHOR, pupil, true);
        assertTrue(registry.dutySchool(teacher, 100).isPresent());
        var staffed = registry.entry(ID).toOptional().orElseThrow();
        assertEquals(MinecraftStudyAreas.Change.REFUSED, registry.recruitTeacher(staffed, pupil));
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, registry.recruitTeacher(staffed, replacement));
        assertTrue(registry.dutySchool(teacher, 100).isEmpty());
        assertTrue(registry.dutySchool(replacement, 100).isPresent());
        var encoded = MinecraftStudyAreas.CODEC.encodeStart(JsonOps.INSTANCE, registry).getOrThrow();
        var restored = MinecraftStudyAreas.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assertTrue(restored.entry(ID).toOptional().orElseThrow().autoStaff());
        assertTrue(restored.dutySchool(replacement, 100).isPresent());
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED,
                restored.assignTeacher(HOME, ANCHOR, java.util.Optional.empty()));
        assertFalse(restored.entry(ID).toOptional().orElseThrow().autoStaff());
        assertTrue(restored.dutySchool(replacement, 100).isEmpty());
    }

    @Test
    void enforcesCapacityAndRejectsDuplicateOrMalformedRecords() {
        var registry = new MinecraftStudyAreas();
        assertEquals(MinecraftStudyAreas.Change.REFUSED, registry.assign(HOME, ANCHOR, TERRITORY));
        assertEquals(MinecraftStudyAreas.Change.REFUSED, registry.assign(HOME, new BlockPoint(-1, 1, 1), AREA));
        for (int i = 1; i <= MinecraftStudyAreas.CAPACITY; i++) {
            var settlement = new Settlement(new UUID(0, i), OWNER, WORLD, TERRITORY, new Revision(1));
            assertEquals(MinecraftStudyAreas.Change.ASSIGNED, registry.assign(settlement, ANCHOR, AREA));
        }
        var extra = new Settlement(new UUID(0, 999), OWNER, WORLD, TERRITORY, new Revision(1));
        assertEquals(MinecraftStudyAreas.Change.REFUSED, registry.assign(extra, ANCHOR, AREA));
        var changed = new Cuboid(AREA.min(), new BlockPoint(8, 8, 8));
        assertEquals(MinecraftStudyAreas.Change.ASSIGNED, registry.assign(HOME, ANCHOR, changed));
        assertEquals(changed, registry.entry(ID).toOptional().orElseThrow().bounds());
        var full = MinecraftStudyAreas.CODEC.encodeStart(JsonOps.INSTANCE, registry).getOrThrow().getAsJsonObject();
        var rows = full.getAsJsonArray("areas");
        rows.add(rows.get(0).deepCopy());
        assertTrue(MinecraftStudyAreas.CODEC.parse(JsonOps.INSTANCE, full).error().isPresent());
        assertTrue(registry.clear(HOME));
        var encoded = MinecraftStudyAreas.CODEC.encodeStart(JsonOps.INSTANCE, registry).getOrThrow().getAsJsonObject();
        var shorter = encoded.getAsJsonArray("areas");
        shorter.add(shorter.get(0).deepCopy());
        assertTrue(MinecraftStudyAreas.CODEC.parse(JsonOps.INSTANCE, encoded).error().isPresent());
        var one = new MinecraftStudyAreas();
        one.assign(HOME, ANCHOR, AREA);
        var invalid = MinecraftStudyAreas.CODEC.encodeStart(JsonOps.INSTANCE, one).getOrThrow().getAsJsonObject();
        var row = invalid.getAsJsonArray("areas").get(0).getAsJsonObject();
        row.add("max", JsonOps.INSTANCE.createIntList(java.util.stream.IntStream.of(1, 1, 1)));
        assertTrue(MinecraftStudyAreas.CODEC.parse(JsonOps.INSTANCE, invalid).error().isPresent());
        row.add("max", JsonOps.INSTANCE.createIntList(java.util.stream.IntStream.of(31, 31, 31)));
        assertTrue(MinecraftStudyAreas.CODEC.parse(JsonOps.INSTANCE, invalid).error().isPresent());
    }
}
