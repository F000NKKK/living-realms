package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenMentorshipTest {
    @Test
    void recordedParentsTakePriorityOnlyAmongUsefulMentorOffers() {
        var mother = new UUID(0, 1);
        var father = new UUID(0, 2);
        var other = new UUID(0, 3);
        var lineage = some((CitizenLineage) new CitizenLineage.Parents(mother, father));
        assertTrue(CitizenMentorship.isParent(lineage, mother));
        assertTrue(CitizenMentorship.isParent(lineage, father));
        assertFalse(CitizenMentorship.isParent(lineage, other));
        assertFalse(CitizenMentorship.isParent(none(), mother));
        assertFalse(CitizenMentorship.isParent(some(new CitizenLineage.Founder()), mother));

        var parent = new CitizenMentorship.MentorPreference(mother, true, 5, 16);
        var expert = new CitizenMentorship.MentorPreference(other, false, 10, 1);
        assertTrue(parent.compareTo(expert) < 0);
        assertTrue(expert.compareTo(parent) > 0);
        assertTrue(new CitizenMentorship.MentorPreference(other, false, 8, 0).compareTo(expert) > 0);
        assertTrue(new CitizenMentorship.MentorPreference(other, false, 10, 4).compareTo(expert) > 0);
        assertTrue(new CitizenMentorship.MentorPreference(father, false, 10, 1).compareTo(expert) < 0);
        assertEquals(0, expert.compareTo(expert));
        assertThrows(IllegalArgumentException.class, () -> new CitizenMentorship.MentorPreference(other, true, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new CitizenMentorship.MentorPreference(other, false, 5, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new CitizenMentorship.MentorPreference(other, false, 5, -1));
        assertThrows(NullPointerException.class, () -> new CitizenMentorship.MentorPreference(null, false, 5, 1));
        assertThrows(NullPointerException.class, () -> expert.compareTo(null));
        assertThrows(NullPointerException.class, () -> CitizenMentorship.isParent(null, other));
        assertThrows(NullPointerException.class, () -> CitizenMentorship.isParent(lineage, null));
    }

    @Test
    void studyAreaIsBoundedAndBothPublicParticipantsMustStandInside() {
        var origin = new BlockPoint(0, 64, 0);
        var last = new BlockPoint(15, 79, 15);
        var outside = new BlockPoint(16, 79, 15);
        var room = new Cuboid(origin, last);
        var territory = new Cuboid(origin, new BlockPoint(40, 100, 40));
        assertTrue(CitizenMentorship.studyAreaEligible(room, territory));
        assertFalse(CitizenMentorship.studyAreaEligible(new Cuboid(origin, outside), territory));
        assertFalse(CitizenMentorship.studyAreaEligible(new Cuboid(new BlockPoint(-1, 64, 0), origin), territory));
        assertFalse(CitizenMentorship.studyAreaEligible(new Cuboid(new BlockPoint(Integer.MIN_VALUE, 0, 0),
                new BlockPoint(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE)), territory));
        assertTrue(CitizenMentorship.lessonAreaAllows(some(room), false, origin, last));
        assertFalse(CitizenMentorship.lessonAreaAllows(some(room), false, outside, last));
        assertFalse(CitizenMentorship.lessonAreaAllows(some(room), false, last, outside));
        assertTrue(CitizenMentorship.lessonAreaAllows(some(room), true, outside, outside));
        assertTrue(CitizenMentorship.lessonAreaAllows(none(), false, outside, outside));
        assertThrows(NullPointerException.class, () -> CitizenMentorship.studyAreaEligible(null, territory));
        assertThrows(NullPointerException.class, () -> CitizenMentorship.studyAreaEligible(room, null));
        assertThrows(NullPointerException.class, () -> CitizenMentorship.lessonAreaAllows(null, false, origin, last));
        assertThrows(NullPointerException.class, () -> CitizenMentorship.lessonAreaAllows(none(), false, null, last));
        assertThrows(NullPointerException.class, () -> CitizenMentorship.lessonAreaAllows(none(), false, origin, null));
    }

    @Test
    void ageBoundariesAllowAdolescentStudentsAndRetiredTeachers() {
        var life = new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 0);
        int adolescent = CitizenLifeProfile.ADOLESCENT_AGE_DAYS;
        int adult = CitizenLifeProfile.ADULT_AGE_DAYS;
        assertFalse(CitizenMentorship.learnerEligible(life, adolescent - 1));
        assertTrue(CitizenMentorship.learnerEligible(life, adolescent));
        assertTrue(CitizenMentorship.learnerEligible(life, adult - 1));
        assertFalse(CitizenMentorship.learnerEligible(life, adult));
        assertFalse(CitizenMentorship.mentorEligible(life, adult - 1));
        assertTrue(CitizenMentorship.mentorEligible(life, adult));
        assertTrue(CitizenMentorship.mentorEligible(life, CitizenLifeProfile.ELDER_AGE_DAYS));
        var extreme = new CitizenLifeProfile(life.sex(), Long.MIN_VALUE);
        assertFalse(CitizenMentorship.learnerEligible(extreme, Long.MAX_VALUE));
        assertTrue(CitizenMentorship.mentorEligible(extreme, Long.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> CitizenMentorship.learnerEligible(life, -1));
        assertThrows(IllegalArgumentException.class, () -> CitizenMentorship.mentorEligible(life, -1));
        assertThrows(NullPointerException.class, () -> CitizenMentorship.learnerEligible(null, 0));
        assertThrows(NullPointerException.class, () -> CitizenMentorship.mentorEligible(null, 0));
    }

    @Test
    void choosesUsefulLessonsDeterministicallyAndSkipsSaturatedTrades() {
        var builder = CitizenSkills.Trade.BUILDER;
        var miner = CitizenSkills.Trade.MINER;
        var empty = CitizenSkills.EMPTY;
        var teacher = empty.gain(builder, 3000).gain(miner, 3000);
        assertTrue(CitizenMentorship.bestTrade(empty, empty).isNone());
        assertEquals(builder, CitizenMentorship.bestTrade(teacher, empty).toOptional().orElseThrow());
        assertEquals(miner, CitizenMentorship.bestTrade(teacher, empty.gain(builder, 5)).toOptional().orElseThrow());
        assertEquals(miner, CitizenMentorship.bestTrade(teacher, empty.gain(builder, 99)).toOptional().orElseThrow());
        assertEquals(builder, CitizenMentorship.bestTrade(teacher, empty.gain(miner, 100)).toOptional().orElseThrow());
        assertTrue(CitizenMentorship.bestTrade(teacher, empty.gain(builder, 100).gain(miner, 100)).isNone());
        assertThrows(NullPointerException.class, () -> CitizenMentorship.bestTrade(null, empty));
        assertThrows(NullPointerException.class, () -> CitizenMentorship.bestTrade(teacher, null));
    }

    @Test
    void onlyRelevantQualifiedKnowledgeCanReachTheBoundedLearningCap() {
        var trade = CitizenSkills.Trade.BUILDER;
        var empty = CitizenSkills.EMPTY;
        int[] xp = {1, 100, 500, 1500, 3000};
        int[] gains = {0, 0, 5, 8, 10};
        for (int i = 0; i < xp.length; i++) {
            var teacher = empty.gain(trade, xp[i]);
            assertEquals(i >= 2, CitizenMentorship.qualified(teacher, trade));
            assertEquals(gains[i], CitizenMentorship.experience(teacher, empty, trade));
            assertEquals(Math.min(gains[i], 1), CitizenMentorship.experience(teacher, empty.gain(trade, 99), trade));
            assertEquals(0, CitizenMentorship.experience(teacher, empty.gain(trade, 100), trade));
            assertEquals(0, CitizenMentorship.experience(teacher, empty.gain(trade, 101), trade));
            assertEquals(0, CitizenMentorship.experience(teacher, empty, CitizenSkills.Trade.MINER));
        }
        assertThrows(NullPointerException.class, () -> CitizenMentorship.qualified(null, trade));
        assertThrows(NullPointerException.class, () -> CitizenMentorship.experience(null, empty, trade));
        assertThrows(NullPointerException.class, () -> CitizenMentorship.experience(empty, null, trade));
    }
}
