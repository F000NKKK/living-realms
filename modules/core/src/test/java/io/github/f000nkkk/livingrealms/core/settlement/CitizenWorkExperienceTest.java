package io.github.f000nkkk.livingrealms.core.settlement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenWorkExperienceTest {
    @Test
    void rewardsOnlyConfirmedUnitsOfTheCorrespondingTrade() {
        var works = CitizenWorkExperience.values();
        var trades = new CitizenSkills.Trade[]{CitizenSkills.Trade.BUILDER, CitizenSkills.Trade.BUILDER,
                CitizenSkills.Trade.WOODWORKER, CitizenSkills.Trade.CRAFTER, CitizenSkills.Trade.MINER,
                CitizenSkills.Trade.FARMER, CitizenSkills.Trade.FARMER};
        int[] rates = {2, 2, 3, 8, 6, 3, 2};
        assertEquals(rates.length, works.length);
        for (int i = 0; i < works.length; i++) {
            var work = works[i];
            assertEquals(trades[i], work.trade());
            assertEquals(0, work.experience(0));
            assertEquals(rates[i], work.experience(1));
            assertEquals(5 * rates[i], work.experience(5));
            assertEquals(CitizenSkills.MAX_EXPERIENCE, work.experience(Integer.MAX_VALUE));
            assertThrows(IllegalArgumentException.class, () -> work.experience(-1));
            var awarded = CitizenSkills.EMPTY.gain(work.trade(), work.experience(5));
            for (var trade : CitizenSkills.Trade.values()) {
                assertEquals(trade == work.trade() ? 5 * rates[i] : 0, awarded.experience(trade));
            }
        }
    }
}
