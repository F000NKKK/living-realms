package io.github.f000nkkk.livingrealms.core.settlement;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.settlement.CitizenSkills.Trade.*;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenEducationBoundaryTest {
    @Test
    void specializationAndSubjectUseStableOffsetsForEveryTie() {
        var order = java.util.List.of(BUILDER, FARMER, CRAFTER, WOODWORKER, MINER);
        for (int i = 0; i < order.size(); i++) {
            var first = order.get(i);
            assertTrue(CitizenSkills.EMPTY.gain(first, 99).specialization().isNone());
            assertEquals(some(first), CitizenSkills.EMPTY.gain(first, 100).specialization());
            for (int j = i + 1; j < order.size(); j++) {
                var second = order.get(j);
                var tied = CitizenSkills.EMPTY.gain(second, 100).gain(first, 100);
                assertEquals(some(first), tied.specialization());
                assertEquals(some(second), tied.gain(second, 1).specialization());
                var education = CitizenEducation.EMPTY.recordLesson(second, 5).recordLesson(first, 5);
                assertEquals(some(first), education.strongestSubject());
                assertEquals(some(second), education.recordLesson(second, 1).strongestSubject());
            }
        }
        assertTrue(CitizenSkills.EMPTY.specialization().isNone());
        assertTrue(CitizenEducation.EMPTY.strongestSubject().isNone());
    }

    @Test
    void lessonCountAndExperienceCapsRejectIndependently() {
        var evidence = CitizenEducation.EMPTY;
        for (int i = 0; i < CitizenEducation.MAX_LESSONS_PER_TRADE; i++) {
            evidence = evidence.recordLesson(FARMER, 1);
        }
        var cappedCount = evidence;
        assertEquals(31, cappedCount.taughtExperience(FARMER));
        assertEquals(31, cappedCount.completedLessons(FARMER));
        assertThrows(IllegalArgumentException.class, () -> cappedCount.recordLesson(FARMER, 1));
        assertEquals(31, cappedCount.completedLessons(FARMER));

        evidence = CitizenEducation.EMPTY;
        for (int i = 0; i < 10; i++) evidence = evidence.recordLesson(BUILDER, 10);
        var cappedXp = evidence;
        assertTrue(cappedXp.certified(BUILDER));
        assertEquals(10, cappedXp.completedLessons(BUILDER));
        assertThrows(IllegalArgumentException.class, () -> cappedXp.recordLesson(BUILDER, 1));
        assertEquals(100, cappedXp.taughtExperience(BUILDER));
    }

    @Test
    void schoolHoursAndSubjectsRejectEachInvalidBoundary() {
        for (int invalid : new int[]{-1, CitizenSchoolPolicy.DAY_TICKS}) {
            assertThrows(IllegalArgumentException.class, () -> new CitizenSchoolPolicy("all", invalid, 0));
            assertThrows(IllegalArgumentException.class, () -> new CitizenSchoolPolicy("all", 0, invalid));
        }
        var policy = new CitizenSchoolPolicy("builder", 23999, 0);
        assertTrue(policy.openAt(23999));
        assertFalse(policy.openAt(24000));
        assertTrue(policy.allows(BUILDER));
        assertFalse(policy.allows(FARMER));
        for (var trade : CitizenSkills.Trade.values()) assertTrue(CitizenSchoolPolicy.DEFAULT.allows(trade));
    }

    @Test
    void studyAreaChecksBothCornersAndWorkAgeRejectsNegativeClock() {
        var territory = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(10, 10, 10));
        assertTrue(CitizenMentorship.studyAreaEligible(territory, territory));
        assertFalse(CitizenMentorship.studyAreaEligible(
                new Cuboid(new BlockPoint(-1, 0, 0), new BlockPoint(1, 1, 1)), territory));
        assertFalse(CitizenMentorship.studyAreaEligible(
                new Cuboid(new BlockPoint(9, 9, 9), new BlockPoint(11, 11, 11)), territory));
        assertFalse(CitizenMentorship.studyAreaEligible(
                new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(100, 100, 100)), territory));
        var adult = new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, -CitizenLifeProfile.ADULT_AGE_DAYS);
        assertTrue(adult.isAdultAt(0));
        assertThrows(IllegalArgumentException.class, () -> adult.isAdultAt(-1));
    }
}
