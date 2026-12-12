package io.github.f000nkkk.livingrealms.core.settlement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenMentorshipTest {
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
