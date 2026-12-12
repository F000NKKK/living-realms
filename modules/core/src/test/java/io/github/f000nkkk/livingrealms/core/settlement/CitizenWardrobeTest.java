package io.github.f000nkkk.livingrealms.core.settlement;

import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.settlement.CitizenWardrobe.*;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenWardrobeTest {
    @Test
    void exactClimateThresholdsAndNonfiniteInput() {
        assertEquals(Climate.UNKNOWN, climate(Float.NaN));
        assertEquals(Climate.UNKNOWN, climate(Float.POSITIVE_INFINITY));
        assertEquals(Climate.UNKNOWN, climate(Float.NEGATIVE_INFINITY));
        assertEquals(Climate.COLD, climate(COLD_THRESHOLD));
        assertEquals(Climate.COLD, climate(-1F));
        assertEquals(Climate.TEMPERATE, climate(Math.nextUp(COLD_THRESHOLD)));
        assertEquals(Climate.TEMPERATE, climate(Math.nextDown(HOT_THRESHOLD)));
        assertEquals(Climate.HOT, climate(HOT_THRESHOLD));
        assertEquals(Climate.HOT, climate(2F));
    }

    @Test
    void clothingDependsOnContextWithoutInventingOccupations() {
        for (var climate : Climate.values()) {
            for (var occupation : Occupation.values()) {
                for (var means : Means.values()) {
                    for (var stage : CitizenLifeProfile.Stage.values()) {
                        var context = new Context(climate, occupation, means);
                        var actual = select(context, stage);
                        int coat = climate == Climate.COLD ? means == Means.COMFORTABLE ? HEAVY : LIGHT
                                : climate == Climate.TEMPERATE && (stage == CitizenLifeProfile.Stage.INFANT
                                || stage == CitizenLifeProfile.Stage.ELDER) ? LIGHT : NONE;
                        int apron = stage != CitizenLifeProfile.Stage.ADULT ? NONE : switch (occupation) {
                            case UNASSIGNED -> NONE;
                            case FARMER, WOODWORKER -> LIGHT;
                            case BUILDER, CRAFTER, MINER -> HEAVY;
                        };
                        assertEquals(new Outfit(coat, apron), actual);
                    }
                }
            }
        }
        assertEquals(new Outfit(NONE, NONE), select(Context.UNKNOWN, CitizenLifeProfile.Stage.ADULT));
    }

    @Test
    void nullContextsAreRejected() {
        assertThrows(NullPointerException.class, () -> new Context(null, Occupation.UNASSIGNED, Means.UNKNOWN));
        assertThrows(NullPointerException.class, () -> new Context(Climate.UNKNOWN, null, Means.UNKNOWN));
        assertThrows(NullPointerException.class, () -> new Context(Climate.UNKNOWN, Occupation.UNASSIGNED, null));
        assertThrows(NullPointerException.class, () -> select(null, CitizenLifeProfile.Stage.ADULT));
        assertThrows(NullPointerException.class, () -> select(Context.UNKNOWN, null));
    }
}
