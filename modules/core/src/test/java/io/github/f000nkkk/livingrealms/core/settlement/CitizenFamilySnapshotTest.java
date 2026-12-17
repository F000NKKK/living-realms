package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenFamilySnapshotTest {
    private static final UUID HOME = id(101);
    private static final UUID ELSEWHERE = id(102);

    private static UUID id(int value) { return new UUID(0, value); }

    private static CitizenPosition.State row(UUID settlement, int citizen, Option<CitizenLineage> lineage) {
        return new CitizenPosition.State(new CitizenPopulation.Identity(id(citizen), settlement),
                none(), none(), none(), lineage);
    }

    @Test
    void includesOnlyVerifiedResidentsAndCapsTheListWithoutCappingTheCount() {
        var residents = new ArrayList<CitizenPosition.State>();
        residents.add(row(HOME, 1, some(new CitizenLineage.Parents(id(2), id(3)))));
        residents.add(row(HOME, 2, some(new CitizenLineage.Founder())));
        residents.add(row(ELSEWHERE, 3, some(new CitizenLineage.Founder())));
        residents.add(row(HOME, 4, none()));
        for (int child = 5; child <= 13; child++) {
            var parents = child % 2 == 0 ? new CitizenLineage.Parents(id(1), id(2))
                    : new CitizenLineage.Parents(id(2), id(1));
            residents.add(row(HOME, child, some(parents)));
        }
        residents.add(row(ELSEWHERE, 14, some(new CitizenLineage.Parents(id(2), id(1)))));
        var family = CitizenFamilySnapshot.inspect(HOME, id(1), residents).toOptional().orElseThrow();
        assertEquals(CitizenFamilySnapshot.Parentage.RECORDED, family.parentage());
        assertEquals(some(id(2)), family.mother());
        assertTrue(family.father().isNone());
        assertEquals(9, family.knownChildren());
        assertEquals(List.of(id(5), id(6), id(7), id(8), id(9), id(10)), family.children());
        assertThrows(UnsupportedOperationException.class, () -> family.children().clear());
        assertTrue(CitizenFamilySnapshot.inspect(ELSEWHERE, id(1), residents).isNone());
        var sameHomeFather = row(HOME, 3, some(new CitizenLineage.Founder()));
        residents.set(2, sameHomeFather);
        assertEquals(some(id(3)), CitizenFamilySnapshot.inspect(HOME, id(1), residents).toOptional().orElseThrow().father());
    }

    @Test
    void unrelatedParentPairsDoNotBecomeChildrenAndExactPreviewLimitIsAccepted() {
        var subject = row(HOME, 1, some(new CitizenLineage.Founder()));
        var unrelated = row(HOME, 2, some(new CitizenLineage.Parents(id(3), id(4))));
        var residents = new ArrayList<CitizenPosition.State>();
        residents.add(subject);
        residents.add(unrelated);
        for (int i = 5; i < 11; i++) {
            residents.add(row(HOME, i, some(new CitizenLineage.Parents(id(1), id(4)))));
        }
        var result = CitizenFamilySnapshot.inspect(HOME, id(1), residents).toOptional().orElseThrow();
        assertEquals(6, result.knownChildren());
        assertEquals(List.of(id(5), id(6), id(7), id(8), id(9), id(10)), result.children());
        assertEquals(CitizenFamilySnapshot.Parentage.UNRECORDED, result.parentage());
        assertTrue(result.mother().isNone());
        assertTrue(result.father().isNone());
    }

    @Test
    void keepsUnknownFounderAndMissingDistinctAndRefusesOversize() {
        var unknown = row(HOME, 1, none());
        var founder = row(HOME, 2, some(new CitizenLineage.Founder()));
        var residents = List.of(unknown, founder);
        assertEquals(CitizenFamilySnapshot.Parentage.UNKNOWN,
                CitizenFamilySnapshot.inspect(HOME, id(1), residents).toOptional().orElseThrow().parentage());
        assertEquals(CitizenFamilySnapshot.Parentage.UNRECORDED,
                CitizenFamilySnapshot.inspect(HOME, id(2), residents).toOptional().orElseThrow().parentage());
        assertTrue(CitizenFamilySnapshot.inspect(HOME, id(3), residents).isNone());
        assertTrue(CitizenFamilySnapshot.inspect(HOME, id(1),
                Collections.nCopies(CitizenPopulation.MAX_ADMISSION_ROWS + 1, unknown)).isNone());
        assertThrows(IllegalArgumentException.class, () -> new CitizenFamilySnapshot(
                CitizenFamilySnapshot.Parentage.UNKNOWN, none(), none(), 7, Collections.nCopies(7, id(2))));
        assertThrows(IllegalArgumentException.class, () -> new CitizenFamilySnapshot(
                CitizenFamilySnapshot.Parentage.UNKNOWN, none(), none(), 0, List.of(id(2))));
    }

    @Test
    void spatialFamilyViewAdmitsMoreThanOnePartitionButRejectsUnboundedInput() {
        var residents = new ArrayList<CitizenPosition.State>();
        residents.add(row(HOME, 1, some(new CitizenLineage.Founder())));
        for (int i = 2; i <= CitizenPopulation.MAX_ADMISSION_ROWS; i++) {
            residents.add(row(ELSEWHERE, i, none()));
        }
        int child = CitizenPopulation.MAX_ADMISSION_ROWS + 1;
        residents.add(row(HOME, child, some(new CitizenLineage.Parents(id(1), id(child + 1)))));
        assertTrue(CitizenFamilySnapshot.inspect(HOME, id(1), residents).isNone());
        var family = CitizenFamilySnapshot.inspectSpatial(HOME, id(1), residents).toOptional().orElseThrow();
        assertEquals(1, family.knownChildren());
        assertEquals(List.of(id(child)), family.children());
        int limit = CitizenSpatialArchive.MAX_PARTITIONS * CitizenPopulation.MAX_ADMISSION_ROWS;
        assertTrue(CitizenFamilySnapshot.inspectSpatial(HOME, id(1),
                Collections.nCopies(limit + 1, residents.getFirst())).isNone());
    }
}
