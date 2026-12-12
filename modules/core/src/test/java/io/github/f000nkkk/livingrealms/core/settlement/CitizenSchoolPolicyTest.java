package io.github.f000nkkk.livingrealms.core.settlement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenSchoolPolicyTest {
    @Test
    void dailyWindowsAreHalfOpenRepeatAndCanWrap() {
        var day = new CitizenSchoolPolicy("all", 1000, 9000);
        assertFalse(day.openAt(999));
        assertTrue(day.openAt(1000));
        assertTrue(day.openAt(8999));
        assertFalse(day.openAt(9000));
        assertTrue(day.openAt(25000));
        var night = new CitizenSchoolPolicy("all", 18000, 2000);
        assertTrue(night.openAt(0));
        assertFalse(night.openAt(2000));
        assertFalse(night.openAt(17999));
        assertTrue(night.openAt(18000));
        assertTrue(night.openAt(23999));
        assertTrue(CitizenSchoolPolicy.DEFAULT.openAt(Long.MAX_VALUE));
        assertTrue(new CitizenSchoolPolicy("miner", 100, 100).openAt(0));
        assertThrows(IllegalArgumentException.class, () -> day.openAt(-1));
    }

    @Test
    void specializationSelectsOnlyUsefulQualifiedInstruction() {
        var mentor = CitizenSkills.EMPTY.gain(CitizenSkills.Trade.BUILDER, 3000)
                .gain(CitizenSkills.Trade.FARMER, 500);
        var farming = new CitizenSchoolPolicy("farmer", 0, 0);
        assertEquals(CitizenSkills.Trade.FARMER,
                farming.bestTrade(mentor, CitizenSkills.EMPTY).toOptional().orElseThrow());
        assertEquals(CitizenSkills.Trade.BUILDER,
                CitizenSchoolPolicy.DEFAULT.bestTrade(mentor, CitizenSkills.EMPTY).toOptional().orElseThrow());
        assertTrue(farming.allows(CitizenSkills.Trade.FARMER));
        assertFalse(farming.allows(CitizenSkills.Trade.BUILDER));
        assertTrue(farming.bestTrade(CitizenSkills.EMPTY, CitizenSkills.EMPTY).isNone());
        assertTrue(farming.bestTrade(mentor, CitizenSkills.EMPTY.gain(CitizenSkills.Trade.FARMER, 100)).isNone());
        assertThrows(IllegalArgumentException.class, () -> new CitizenSchoolPolicy("unknown", 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new CitizenSchoolPolicy("FARMER", 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new CitizenSchoolPolicy("all", -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new CitizenSchoolPolicy("all", 0, 24000));
    }
}
