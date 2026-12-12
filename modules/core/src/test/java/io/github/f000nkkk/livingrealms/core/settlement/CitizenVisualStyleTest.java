package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenVisualStyleTest {
    private static final UUID ID = new UUID(7, 11);
    private static final CitizenGenetics.Genome EMPTY = new CitizenGenetics.Genome(0);
    private static final CitizenLifeProfile.Sex FEMALE = CitizenLifeProfile.Sex.FEMALE;
    private static final CitizenLifeProfile.Stage ADULT = CitizenLifeProfile.Stage.ADULT;

    private static int variant(int key, CitizenVisualStyle.Layer layer) {
        return CitizenVisualStyle.variant(key, layer);
    }

    @Test
    void allLayersStayWithinCatalogAndAreDeterministic() {
        for (int index = 0; index < 256; index++) {
            var id = new UUID(index, -index);
            var genome = CitizenGenetics.founder(42, id);
            for (var stage : CitizenLifeProfile.Stage.values()) {
                for (var sex : CitizenLifeProfile.Sex.values()) {
                    int key = CitizenVisualStyle.derive(genome, id, sex, stage);
                    assertEquals(key, CitizenVisualStyle.derive(genome, id, sex, stage));
                    for (var layer : CitizenVisualStyle.Layer.values()) {
                        assertTrue(variant(key, layer) >= 0);
                        assertTrue(variant(key, layer) < CitizenVisualStyle.VARIANTS);
                    }
                }
            }
        }
    }

    @Test
    void individualLociAndClothingAreIndependent() {
        int base = CitizenVisualStyle.derive(EMPTY, ID, FEMALE, ADULT);
        for (var locus : CitizenGenetics.Locus.values()) {
            int changed = CitizenVisualStyle.derive(new CitizenGenetics.Genome(1L << (8 * locus.ordinal())), ID, FEMALE, ADULT);
            var expected = switch (locus) {
                case SKIN -> CitizenVisualStyle.Layer.SKIN;
                case EYES -> CitizenVisualStyle.Layer.EYES;
                case HAIR -> CitizenVisualStyle.Layer.HAIR;
                case FACE -> CitizenVisualStyle.Layer.FACE;
                case NOSE -> CitizenVisualStyle.Layer.NOSE;
                case EYEBROWS -> CitizenVisualStyle.Layer.EYEBROWS;
                case LIPS -> CitizenVisualStyle.Layer.LIPS;
                case HEIGHT -> null;
            };
            for (var layer : CitizenVisualStyle.Layer.values()) {
                assertEquals(expected == layer ? 1 : variant(base, layer), variant(changed, layer));
            }
        }
        for (var stage : CitizenLifeProfile.Stage.values()) {
            int key = CitizenVisualStyle.derive(EMPTY, ID, FEMALE, stage);
            assertEquals(Math.floorMod(ID.hashCode() + stage.ordinal(), 3), variant(key, CitizenVisualStyle.Layer.SHIRT));
            assertEquals(variant(key, CitizenVisualStyle.Layer.SHIRT), variant(key, CitizenVisualStyle.Layer.TROUSERS));
            assertEquals(variant(key, CitizenVisualStyle.Layer.SHIRT), variant(key, CitizenVisualStyle.Layer.BOOTS));
        }
        assertEquals(0, variant(CitizenVisualStyle.derive(EMPTY, ID, CitizenLifeProfile.Sex.MALE, ADULT), CitizenVisualStyle.Layer.HAIR));
    }

    @Test
    void hairstylesAreIndependentOfPigmentAndInfantsHaveShortHair() {
        for (int i = 0; i < 6; i++) {
            var id = new UUID(0, i);
            int male = CitizenVisualStyle.derive(EMPTY, id, CitizenLifeProfile.Sex.MALE, ADULT);
            int female = CitizenVisualStyle.derive(EMPTY, id, FEMALE, ADULT);
            assertEquals(i % 2, CitizenVisualStyle.hairStyle(male));
            assertEquals(i % 2 + 1, CitizenVisualStyle.hairStyle(female));
            int recolored = CitizenVisualStyle.derive(new CitizenGenetics.Genome(1L << 16), id, FEMALE, ADULT);
            assertEquals(CitizenVisualStyle.hairStyle(female), CitizenVisualStyle.hairStyle(recolored));
            assertEquals(1, variant(recolored, CitizenVisualStyle.Layer.HAIR));
            assertEquals(0, CitizenVisualStyle.hairStyle(CitizenVisualStyle.derive(EMPTY, id, FEMALE,
                    CitizenLifeProfile.Stage.INFANT)));
        }
        assertEquals(0, CitizenVisualStyle.hairStyle(CitizenVisualStyle.NO_STYLE));
    }

    @Test
    void ageMarksAndFacialHairFollowBiologicalStage() {
        var seen = new java.util.HashSet<Integer>();
        for (int i = 0; i < 12; i++) {
            var id = new UUID(0, i * 256L + i % 2);
            for (var sex : CitizenLifeProfile.Sex.values()) {
                for (var stage : CitizenLifeProfile.Stage.values()) {
                    int key = CitizenVisualStyle.derive(EMPTY, id, sex, stage);
                    assertEquals(stage == CitizenLifeProfile.Stage.ELDER ? 1 + Math.floorMod(id.hashCode(), 2) : 0,
                            variant(key, CitizenVisualStyle.Layer.AGE_MARKS));
                    int beard = variant(key, CitizenVisualStyle.Layer.BEARD);
                    if (sex == CitizenLifeProfile.Sex.MALE
                            && (stage == CitizenLifeProfile.Stage.ADULT || stage == CitizenLifeProfile.Stage.ELDER)) {
                        assertEquals(Math.floorMod(Integer.rotateRight(id.hashCode(), 8), 3), beard);
                        seen.add(beard);
                    } else {
                        assertEquals(0, beard);
                    }
                }
            }
        }
        assertEquals(java.util.Set.of(0, 1, 2), seen);
    }

    @Test
    void wardrobeChangesOnlyOuterwearAndApron() {
        int base = CitizenVisualStyle.derive(EMPTY, ID, FEMALE, ADULT);
        var context = new CitizenWardrobe.Context(CitizenWardrobe.Climate.COLD,
                CitizenWardrobe.Occupation.BUILDER, CitizenWardrobe.Means.COMFORTABLE);
        int clothed = CitizenVisualStyle.derive(EMPTY, ID, FEMALE, ADULT, context);
        for (var layer : CitizenVisualStyle.Layer.values()) {
            int expected = layer == CitizenVisualStyle.Layer.COAT || layer == CitizenVisualStyle.Layer.APRON
                    ? CitizenWardrobe.HEAVY : variant(base, layer);
            assertEquals(expected, variant(clothed, layer));
        }
    }

    @Test
    void changingWorkOnlyChangesApronAndRetirementRestoresOrdinaryClothes() {
        for (var stage : CitizenLifeProfile.Stage.values()) {
            var idle = new CitizenWardrobe.Context(CitizenWardrobe.Climate.TEMPERATE,
                    CitizenWardrobe.Occupation.UNASSIGNED, CitizenWardrobe.Means.UNKNOWN);
            int base = CitizenVisualStyle.derive(EMPTY, ID, FEMALE, stage, idle);
            for (var occupation : CitizenWardrobe.Occupation.values()) {
                var job = new CitizenWardrobe.Context(idle.climate(), occupation, idle.means());
                int working = CitizenVisualStyle.derive(EMPTY, ID, FEMALE, stage, job);
                for (var layer : CitizenVisualStyle.Layer.values()) {
                    int expected = layer == CitizenVisualStyle.Layer.APRON
                            ? CitizenWardrobe.select(job, stage).apron() : variant(base, layer);
                    assertEquals(expected, variant(working, layer));
                }
                assertEquals(CitizenVisualStyle.hairStyle(base), CitizenVisualStyle.hairStyle(working));
                assertEquals(base, CitizenVisualStyle.derive(EMPTY, ID, FEMALE, stage, idle));
            }
        }
    }

    @Test
    void invalidKeysFallbackAndNullContractsReject() {
        for (var layer : CitizenVisualStyle.Layer.values()) assertEquals(0, variant(CitizenVisualStyle.NO_STYLE, layer));
        assertThrows(NullPointerException.class, () -> CitizenVisualStyle.derive(null, ID, FEMALE, ADULT));
        assertThrows(NullPointerException.class, () -> CitizenVisualStyle.derive(EMPTY, null, FEMALE, ADULT));
        assertThrows(NullPointerException.class, () -> CitizenVisualStyle.derive(EMPTY, ID, null, ADULT));
        assertThrows(NullPointerException.class, () -> CitizenVisualStyle.derive(EMPTY, ID, FEMALE, null));
        assertThrows(NullPointerException.class, () -> variant(0, null));
    }
}
