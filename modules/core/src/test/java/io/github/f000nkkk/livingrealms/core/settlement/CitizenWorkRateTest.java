package io.github.f000nkkk.livingrealms.core.settlement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenWorkRateTest {
    @Test
    void ranksReduceOnlyTheWorkIntervalWithUpwardRounding() {
        int[] percentages = {100, 90, 80, 70, 60};
        long[] craft = {22, 20, 18, 16, 14};
        long[] stone = {9, 9, 8, 7, 6};
        long[] shortWork = {4, 4, 4, 3, 3};
        int i = 0;
        for (var rank : CitizenSkills.Rank.values()) {
            assertEquals(percentages[i], CitizenWorkRate.percent(rank));
            assertEquals(craft[i], CitizenWorkRate.duration(rank, 22, 4));
            assertEquals(stone[i], CitizenWorkRate.duration(rank, 9, 5));
            assertEquals(shortWork[i], CitizenWorkRate.duration(rank, 4, 3));
            assertEquals(5, CitizenWorkRate.duration(rank, 5, 5));
            i++;
        }
    }

    @Test
    void durationNeverExceedsBaseOrFallsBelowMinimumAndCannotOverflow() {
        for (long base = 1; base <= 120; base++) {
            for (long floor = 1; floor <= base; floor++) {
                long previous = base;
                for (var rank : CitizenSkills.Rank.values()) {
                    long ticks = CitizenWorkRate.duration(rank, base, floor);
                    assertTrue(ticks <= previous);
                    assertTrue(ticks >= floor);
                    assertEquals(Math.max(floor, (base * CitizenWorkRate.percent(rank) + 99) / 100), ticks);
                    previous = ticks;
                }
            }
        }
        for (var rank : CitizenSkills.Rank.values()) {
            long base = Long.MAX_VALUE;
            var expected = java.math.BigInteger.valueOf(base)
                    .multiply(java.math.BigInteger.valueOf(CitizenWorkRate.percent(rank)))
                    .add(java.math.BigInteger.valueOf(99)).divide(java.math.BigInteger.valueOf(100));
            assertEquals(expected.longValueExact(), CitizenWorkRate.duration(rank, base, 1));
        }
    }

    @Test
    void rejectsInvalidTimingContracts() {
        var rank = CitizenSkills.Rank.NOVICE;
        assertThrows(IllegalArgumentException.class, () -> CitizenWorkRate.duration(rank, 4, 0));
        assertThrows(IllegalArgumentException.class, () -> CitizenWorkRate.duration(rank, 3, 4));
        assertThrows(IllegalArgumentException.class, () -> CitizenWorkRate.duration(rank, -1, 1));
        assertThrows(NullPointerException.class, () -> CitizenWorkRate.duration(null, 4, 1));
    }
}
