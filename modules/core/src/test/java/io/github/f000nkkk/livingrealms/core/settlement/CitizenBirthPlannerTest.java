package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenBirthPlannerTest {
    private static final UUID HOME = new UUID(1, 2), MOTHER = new UUID(3, 4), FATHER = new UUID(5, 6),
            CHILD = new UUID(7, 8), OTHER = new UUID(9, 10), ANCESTOR = new UUID(11, 12),
            SECOND_ANCESTOR = new UUID(13, 14), THIRD_ANCESTOR = new UUID(15, 16);
    private static final CitizenGenetics.Genome MATERNAL = new CitizenGenetics.Genome(0x0123456789abcdefL);
    private static final CitizenGenetics.Genome PATERNAL = new CitizenGenetics.Genome(0xfedcba9876543210L);
    private static final CitizenLifeProfile.Sex FEMALE = CitizenLifeProfile.Sex.FEMALE;
    private static final CitizenLifeProfile.Sex MALE = CitizenLifeProfile.Sex.MALE;
    private static final long ADULT_BIRTH_DAY = -25L * 365;
    private static final CitizenBirthPlanner.Parent MOM = parent(MOTHER, HOME, FEMALE, ADULT_BIRTH_DAY);
    private static final CitizenBirthPlanner.Parent DAD = parent(FATHER, HOME, MALE, ADULT_BIRTH_DAY);

    private static CitizenBirthPlanner.Parent parent(UUID id, UUID home, CitizenLifeProfile.Sex sex, long birth) {
        return new CitizenBirthPlanner.Parent(id, home, new CitizenLifeProfile(sex, birth), sex == FEMALE ? MATERNAL : PATERNAL);
    }

    private static Map<UUID, CitizenLineage> founders() {
        var result = new HashMap<UUID, CitizenLineage>();
        for (var id : new UUID[]{MOTHER, FATHER, ANCESTOR, SECOND_ANCESTOR, THIRD_ANCESTOR}) {
            result.put(id, new CitizenLineage.Founder());
        }
        return result;
    }

    private static Option<CitizenLineage> lookup(Map<UUID, CitizenLineage> ancestry, UUID id) {
        var found = ancestry.get(id);
        return found == null ? none() : some(found);
    }

    private static void refuses(CitizenBirthPlanner.Failure reason, UUID child, CitizenBirthPlanner.Parent mother,
            CitizenBirthPlanner.Parent father, boolean resources, Map<UUID, CitizenLineage> ancestry) {
        assertTrue(CitizenBirthPlanner.plan(42, 0, child, mother, father, resources, id -> lookup(ancestry, id))
                .isErrAnd(reason::equals));
    }

    @Test
    void newbornInheritsOneAlleleFromEachParentAndBothSexesAreReachable() {
        var ancestry = founders();
        var sexes = java.util.EnumSet.noneOf(CitizenLifeProfile.Sex.class);
        for (int index = 0; index < 64; index++) {
            var id = new UUID(100, index);
            var child = CitizenBirthPlanner.plan(42, 9, id, MOM, DAD, true, key -> lookup(ancestry, key))
                    .ok().toOptional().orElseThrow();
            assertEquals(id, child.id());
            assertEquals(HOME, child.settlement());
            assertEquals(9, child.life().birthDay());
            assertEquals(new CitizenLineage.Parents(MOTHER, FATHER), child.lineage());
            assertEquals(CitizenGenetics.inherit(42, id, MATERNAL, PATERNAL), child.genome());
            sexes.add(child.life().sex());
        }
        assertEquals(java.util.EnumSet.allOf(CitizenLifeProfile.Sex.class), sexes);
    }

    @Test
    void rejectsEveryAdmissionReasonAndBothSidesOfCompoundConditions() {
        var ancestry = founders();
        refuses(CitizenBirthPlanner.Failure.SAME_PARENT, CHILD, MOM, MOM, true, ancestry);
        refuses(CitizenBirthPlanner.Failure.CHILD_ID_CONFLICT, MOTHER, MOM, DAD, true, ancestry);
        refuses(CitizenBirthPlanner.Failure.CHILD_ID_CONFLICT, FATHER, MOM, DAD, true, ancestry);
        ancestry.put(CHILD, new CitizenLineage.Founder());
        refuses(CitizenBirthPlanner.Failure.CHILD_ID_CONFLICT, CHILD, MOM, DAD, true, ancestry);
        ancestry.remove(CHILD);
        refuses(CitizenBirthPlanner.Failure.WRONG_SEX, CHILD, parent(MOTHER, HOME, MALE, ADULT_BIRTH_DAY), DAD, true, ancestry);
        refuses(CitizenBirthPlanner.Failure.WRONG_SEX, CHILD, MOM, parent(FATHER, HOME, FEMALE, ADULT_BIRTH_DAY), true, ancestry);
        refuses(CitizenBirthPlanner.Failure.NOT_ADULT, CHILD, parent(MOTHER, HOME, FEMALE, 1), DAD, true, ancestry);
        refuses(CitizenBirthPlanner.Failure.NOT_ADULT, CHILD, MOM, parent(FATHER, HOME, MALE, 1), true, ancestry);
        refuses(CitizenBirthPlanner.Failure.NOT_ADULT, CHILD, parent(MOTHER, HOME, FEMALE, 0), DAD, true, ancestry);
        refuses(CitizenBirthPlanner.Failure.NOT_ADULT, CHILD, MOM, parent(FATHER, HOME, MALE, -66L * 365), true, ancestry);
        refuses(CitizenBirthPlanner.Failure.DIFFERENT_SETTLEMENT, CHILD, MOM, parent(FATHER, OTHER, MALE, ADULT_BIRTH_DAY), true, ancestry);
        refuses(CitizenBirthPlanner.Failure.INSUFFICIENT_RESOURCES, CHILD, MOM, DAD, false, ancestry);
        ancestry.remove(MOTHER);
        refuses(CitizenBirthPlanner.Failure.UNKNOWN_ANCESTRY, CHILD, MOM, DAD, true, ancestry);
        ancestry.put(MOTHER, new CitizenLineage.Founder());
        ancestry.remove(FATHER);
        refuses(CitizenBirthPlanner.Failure.UNKNOWN_ANCESTRY, CHILD, MOM, DAD, true, ancestry);
    }

    @Test
    void ancestryRejectsSharedAncestorsCyclesAndMissingLinksAtEveryDepth() {
        var ancestry = founders();
        ancestry.put(MOTHER, new CitizenLineage.Parents(ANCESTOR, SECOND_ANCESTOR));
        ancestry.put(FATHER, new CitizenLineage.Parents(ANCESTOR, THIRD_ANCESTOR));
        refuses(CitizenBirthPlanner.Failure.RELATED, CHILD, MOM, DAD, true, ancestry);
        ancestry.put(FATHER, new CitizenLineage.Founder());
        ancestry.put(ANCESTOR, new CitizenLineage.Parents(MOTHER, THIRD_ANCESTOR));
        refuses(CitizenBirthPlanner.Failure.UNKNOWN_ANCESTRY, CHILD, MOM, DAD, true, ancestry);
        ancestry.put(ANCESTOR, new CitizenLineage.Parents(OTHER, THIRD_ANCESTOR));
        refuses(CitizenBirthPlanner.Failure.UNKNOWN_ANCESTRY, CHILD, MOM, DAD, true, ancestry);
        ancestry.put(OTHER, new CitizenLineage.Founder());
        ancestry.remove(THIRD_ANCESTOR);
        refuses(CitizenBirthPlanner.Failure.UNKNOWN_ANCESTRY, CHILD, MOM, DAD, true, ancestry);
        ancestry.put(THIRD_ANCESTOR, new CitizenLineage.Parents(CHILD, FATHER));
        // At the documented two-generation boundary the third-generation link is not traversed.
        assertTrue(CitizenBirthPlanner.plan(42, 0, CHILD, MOM, DAD, true, id -> lookup(ancestry, id)).isOk());
    }

    @Test
    void rejectsNullContractsAndDuplicateParents() {
        assertThrows(NullPointerException.class, () -> new CitizenBirthPlanner.Parent(null, HOME, MOM.life(), MATERNAL));
        assertThrows(NullPointerException.class, () -> new CitizenBirthPlanner.Parent(MOTHER, null, MOM.life(), MATERNAL));
        assertThrows(NullPointerException.class, () -> new CitizenBirthPlanner.Parent(MOTHER, HOME, null, MATERNAL));
        assertThrows(NullPointerException.class, () -> new CitizenBirthPlanner.Parent(MOTHER, HOME, MOM.life(), null));
        assertThrows(NullPointerException.class, () -> new CitizenLineage.Parents(null, FATHER));
        assertThrows(NullPointerException.class, () -> new CitizenLineage.Parents(MOTHER, null));
        assertThrows(IllegalArgumentException.class, () -> new CitizenLineage.Parents(MOTHER, MOTHER));
        assertThrows(NullPointerException.class, () -> CitizenBirthPlanner.plan(42, 0, null, MOM, DAD, true, id -> none()));
        assertThrows(NullPointerException.class, () -> CitizenBirthPlanner.plan(42, 0, CHILD, null, DAD, true, id -> none()));
        assertThrows(NullPointerException.class, () -> CitizenBirthPlanner.plan(42, 0, CHILD, MOM, null, true, id -> none()));
        assertThrows(NullPointerException.class, () -> CitizenBirthPlanner.plan(42, 0, CHILD, MOM, DAD, true, null));
    }
}
