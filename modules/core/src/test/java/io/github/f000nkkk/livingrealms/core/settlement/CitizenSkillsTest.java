package io.github.f000nkkk.livingrealms.core.settlement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenSkillsTest {
    @Test
    void fieldsAreIndependentAndSaturateWithoutOverflow() {
        for (var trade : CitizenSkills.Trade.values()) {
            var profile = CitizenSkills.EMPTY.gain(trade, Integer.MAX_VALUE);
            assertEquals(CitizenSkills.MAX_EXPERIENCE, profile.experience(trade));
            assertEquals(profile, profile.gain(trade, 1));
            for (var other : CitizenSkills.Trade.values()) {
                assertEquals(other == trade ? CitizenSkills.MAX_EXPERIENCE : 0, profile.experience(other));
            }
            assertEquals(trade, profile.specialization().toOptional().orElseThrow());
            assertEquals(profile, new CitizenSkills(profile.packed()));
        }
        var all = CitizenSkills.EMPTY;
        for (var trade : CitizenSkills.Trade.values()) all = all.gain(trade, Integer.MAX_VALUE);
        assertEquals((1L << 60) - 1, all.packed());
        assertEquals(CitizenSkills.Trade.BUILDER, all.specialization().toOptional().orElseThrow());
    }

    @Test
    void rankBoundariesAndStableSpecialization() {
        var builder = CitizenSkills.Trade.BUILDER;
        var miner = CitizenSkills.Trade.MINER;
        int[] xp = {1, 99, 100, 499, 500, 1499, 1500, 2999, 3000, 4095};
        var expected = new CitizenSkills.Rank[]{CitizenSkills.Rank.NOVICE, CitizenSkills.Rank.NOVICE,
                CitizenSkills.Rank.APPRENTICE, CitizenSkills.Rank.APPRENTICE, CitizenSkills.Rank.JOURNEYMAN,
                CitizenSkills.Rank.JOURNEYMAN, CitizenSkills.Rank.EXPERT, CitizenSkills.Rank.EXPERT,
                CitizenSkills.Rank.MASTER, CitizenSkills.Rank.MASTER};
        assertTrue(CitizenSkills.EMPTY.specialization().isNone());
        for (int i = 0; i < xp.length; i++) {
            var profile = CitizenSkills.EMPTY.gain(builder, xp[i]);
            assertEquals(expected[i], profile.rank(builder));
            assertEquals(xp[i] >= 100, profile.specialization().isSome());
        }
        var tied = CitizenSkills.EMPTY.gain(miner, 150).gain(builder, 150);
        assertEquals(builder, tied.specialization().toOptional().orElseThrow());
        assertEquals(miner, tied.gain(miner, 1).specialization().toOptional().orElseThrow());
    }

    @Test
    void invalidPackedValuesAndAwardsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new CitizenSkills(-1));
        assertThrows(IllegalArgumentException.class, () -> new CitizenSkills(1L << 60));
        assertThrows(IllegalArgumentException.class, () -> CitizenSkills.EMPTY.gain(CitizenSkills.Trade.MINER, 0));
        assertThrows(IllegalArgumentException.class, () -> CitizenSkills.EMPTY.gain(CitizenSkills.Trade.MINER, -1));
        assertThrows(NullPointerException.class, () -> CitizenSkills.EMPTY.gain(null, 1));
        assertThrows(NullPointerException.class, () -> CitizenSkills.EMPTY.experience(null));
    }
}
