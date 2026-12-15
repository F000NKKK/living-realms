package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch.Observation.BLOCKED;
import static io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch.Observation.CANDIDATE;
import static io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch.Observation.UNAVAILABLE;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenSpawnSearchTest {

    private static final BlockPoint ANCHOR = new BlockPoint(0, 64, 0);
    private static final Cuboid TERRITORY = new Cuboid(new BlockPoint(-16, -64, -16),
            new BlockPoint(16, 319, 16));

    @Test
    void recoveryRanksMeasuredHeightAndDistanceWithStableTies() {
        var original = new CitizenPosition.Rest(ANCHOR, 512);
        var sameCell = new CitizenPosition.Rest(ANCHOR, 0);
        var east = new CitizenPosition.Rest(new BlockPoint(1, 64, 0), 512);
        var west = new CitizenPosition.Rest(new BlockPoint(-1, 64, 0), 512);
        var far = new CitizenPosition.Rest(new BlockPoint(-2, 63, -2), 0);
        var map = java.util.Map.of(ANCHOR, sameCell, east.point(), east, west.point(), west, far.point(), far);
        assertEquals(sameCell, CitizenSpawnSearch.nearestRest(TERRITORY, original,
                point -> io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable(map.get(point)))
                .toOptional().orElseThrow());
        assertEquals(west, CitizenSpawnSearch.nearestRest(TERRITORY, original, point ->
                io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable(
                        point.equals(ANCHOR) ? original : map.get(point))).toOptional().orElseThrow());
        assertTrue(CitizenSpawnSearch.nearestRest(TERRITORY, original,
                point -> io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(original)).isNone());
        var visits = new ArrayList<BlockPoint>();
        assertEquals(east, CitizenSpawnSearch.nearestRest(TERRITORY, original, point -> {
            visits.add(point);
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(east);
        }).toOptional().orElseThrow());
        assertEquals(CitizenSpawnSearch.MAX_PROBES, visits.size());
        assertTrue(CitizenSpawnSearch.withinRecovery(ANCHOR, far.point()));
        assertFalse(CitizenSpawnSearch.withinRecovery(ANCHOR, new BlockPoint(3, 64, 0)));
        assertFalse(CitizenSpawnSearch.withinRecovery(ANCHOR, new BlockPoint(0, 62, 0)));
        assertFalse(CitizenSpawnSearch.withinRecovery(ANCHOR, new BlockPoint(0, 64, 3)));
    }

    @Test
    void foundingKeepsNearbyCandidatesFirstAndFindsTheRestOnAHigherTerrace() {
        var near = new BlockPoint(-1, 64, 0);
        var terrace = List.of(new BlockPoint(3, 66, 0), new BlockPoint(3, 66, 1),
                new BlockPoint(3, 66, 2));
        var visits = new java.util.HashSet<BlockPoint>();
        var survey = CitizenSpawnSearch.surveyFounding(TERRITORY, ANCHOR, 4, feet -> {
            assertTrue(visits.add(feet));
            return feet.equals(near) || terrace.contains(feet) ? CANDIDATE : BLOCKED;
        }).ok().toOptional().orElseThrow();
        assertEquals(List.of(near, terrace.get(0), terrace.get(1), terrace.get(2)), survey.candidates());
        assertFalse(survey.incomplete());
        assertTrue(visits.size() <= CitizenSpawnSearch.MAX_FOUNDING_PROBES);
        assertFalse(CitizenSpawnSearch.withinRecovery(ANCHOR, terrace.getFirst()));
    }

    @Test
    void foundingScansOnlyLoadedAuthorizedBoundsAndReportsUnknownSeparately() {
        var near = new BlockPoint(1, 64, 0);
        var unknown = new BlockPoint(3, 66, 0);
        var visits = new java.util.HashSet<BlockPoint>();
        var survey = CitizenSpawnSearch.surveyFounding(TERRITORY, ANCHOR, 4, feet -> {
            assertTrue(visits.add(feet));
            return feet.equals(near) ? CANDIDATE : feet.equals(unknown) ? UNAVAILABLE : BLOCKED;
        }).ok().toOptional().orElseThrow();
        assertEquals(CitizenSpawnSearch.MAX_FOUNDING_PROBES, visits.size());
        assertEquals(List.of(near), survey.candidates());
        assertTrue(survey.incomplete());
        var clipped = new Cuboid(new BlockPoint(0, 63, 0), new BlockPoint(2, 65, 2));
        var clippedSurvey = CitizenSpawnSearch.surveyFounding(clipped, ANCHOR, 4, feet -> {
            assertTrue(clipped.contains(feet));
            assertEquals(64, feet.y());
            return BLOCKED;
        }).ok().toOptional().orElseThrow();
        assertTrue(clippedSurvey.candidates().isEmpty());
        assertFalse(clippedSurvey.incomplete());
        assertTrue(CitizenSpawnSearch.surveyFounding(clipped, new BlockPoint(3, 64, 0), 4,
                point -> fail("outside plot")).isErrAnd(CitizenSpawnSearch.Failure.ANCHOR_OUTSIDE::equals));
        assertThrows(IllegalArgumentException.class,
                () -> CitizenSpawnSearch.surveyFounding(clipped, ANCHOR, 0, point -> BLOCKED));
        assertThrows(IllegalArgumentException.class, () -> CitizenSpawnSearch.surveyFounding(clipped, ANCHOR,
                CitizenSpawnSearch.MAX_PROBES + 1, point -> BLOCKED));
    }

    @Test
    void deterministicFullSearchAndEarlySuccess() {
        var seen = new ArrayList<BlockPoint>();
        assertTrue(CitizenSpawnSearch.find(TERRITORY, ANCHOR, point -> {
            seen.add(point);
            return BLOCKED;
        }).isErrAnd(CitizenSpawnSearch.Failure.NO_CANDIDATE::equals));
        assertEquals(75, CitizenSpawnSearch.MAX_PROBES);
        assertEquals(CitizenSpawnSearch.MAX_PROBES, seen.size());
        var expected = new ArrayList<BlockPoint>();
        for (int y = 63; y <= 65; y++) {
            for (int z = -2; z <= 2; z++) {
                for (int x = -2; x <= 2; x++) {
                    expected.add(new BlockPoint(x, y, z));
                }
            }
        }
        assertEquals(expected, seen);
        seen.clear();
        var target = expected.get(3);
        assertEquals(target, CitizenSpawnSearch.find(TERRITORY, ANCHOR, point -> {
            seen.add(point);
            return point.equals(target) ? CANDIDATE : BLOCKED;
        }).ok().toOptional().orElseThrow());
        assertEquals(expected.subList(0, 4), seen);
    }

    @Test
    void unavailableTerrainDoesNotMeanAbsenceOrPreventLaterCandidate() {
        var first = new BlockPoint(-2, 63, -2);
        var second = new BlockPoint(-1, 63, -2);
        assertTrue(CitizenSpawnSearch.find(TERRITORY, ANCHOR,
                point -> point.equals(first) ? UNAVAILABLE : BLOCKED)
                .isErrAnd(CitizenSpawnSearch.Failure.INCOMPLETE::equals));
        assertEquals(second, CitizenSpawnSearch.find(TERRITORY, ANCHOR, point -> {
            if (point.equals(first)) {
                return UNAVAILABLE;
            }
            return point.equals(second) ? CANDIDATE : BLOCKED;
        }).ok().toOptional().orElseThrow());
    }

    @Test
    void foundersNeedFourDistinctLoadedSpacesWithoutRescanning() {
        var seen = new ArrayList<BlockPoint>();
        var candidates = List.of(new BlockPoint(-1, 64, 0), new BlockPoint(0, 64, -1),
                new BlockPoint(1, 64, 0), new BlockPoint(2, 64, 0));
        var found = CitizenSpawnSearch.findDistinct(TERRITORY, ANCHOR, 4, feet -> {
            seen.add(feet);
            return candidates.contains(feet) ? CANDIDATE : BLOCKED;
        });
        assertEquals(List.of(candidates.get(1), candidates.get(0), candidates.get(2), candidates.get(3)),
                found.ok().toOptional().orElseThrow());
        assertEquals(seen.size(), seen.stream().distinct().count());
        assertTrue(seen.size() <= CitizenSpawnSearch.MAX_PROBES);
        assertTrue(CitizenSpawnSearch.findDistinct(TERRITORY, ANCHOR, 4,
                feet -> candidates.subList(0, 3).contains(feet) ? CANDIDATE : BLOCKED)
                .isErrAnd(CitizenSpawnSearch.Failure.NO_CANDIDATE::equals));
        assertTrue(CitizenSpawnSearch.findDistinct(TERRITORY, ANCHOR, 4,
                feet -> candidates.subList(0, 3).contains(feet) ? CANDIDATE : UNAVAILABLE)
                .isErrAnd(CitizenSpawnSearch.Failure.INCOMPLETE::equals));
        assertThrows(IllegalArgumentException.class, () -> CitizenSpawnSearch.findDistinct(
                TERRITORY, ANCHOR, 0, feet -> BLOCKED));
        assertThrows(IllegalArgumentException.class, () -> CitizenSpawnSearch.findDistinct(
                TERRITORY, ANCHOR, CitizenSpawnSearch.MAX_PROBES + 1, feet -> BLOCKED));
    }

    @Test
    void clipsAtEveryTerritoryEdgeAndRequiresSupportAndHeadroom() {
        var small = new Cuboid(new BlockPoint(-1, 63, -1), new BlockPoint(1, 65, 1));
        var seen = new ArrayList<BlockPoint>();
        for (var anchor : List.of(small.min(), small.max())) {
            seen.clear();
            assertTrue(CitizenSpawnSearch.find(small, anchor, point -> {
                seen.add(point);
                return BLOCKED;
            }).isErr());
            assertEquals(9, seen.size());
            assertEquals(new BlockPoint(-1, 64, -1), seen.getFirst());
            assertEquals(new BlockPoint(1, 64, 1), seen.getLast());
            assertTrue(seen.stream().allMatch(point -> point.y() == 64 && small.contains(point)));
        }
        for (int height : new int[]{0, 1}) {
            var thin = new Cuboid(ANCHOR, new BlockPoint(0, ANCHOR.y() + height, 0));
            assertTrue(CitizenSpawnSearch.find(thin, ANCHOR, point -> {
                throw new AssertionError("No complete body column");
            }).isErrAnd(CitizenSpawnSearch.Failure.NO_CANDIDATE::equals));
        }
    }

    @Test
    void coordinateExtremesDoNotWrapOrHang() {
        var limits = new Cuboid(new BlockPoint(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE),
                new BlockPoint(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE));
        for (var anchor : List.of(limits.min(), limits.max())) {
            var seen = new ArrayList<BlockPoint>();
            assertTrue(CitizenSpawnSearch.find(limits, anchor, point -> {
                seen.add(point);
                return BLOCKED;
            }).isErr());
            assertEquals(9, seen.size());
            int expectedY = anchor.equals(limits.min()) ? Integer.MIN_VALUE + 1 : Integer.MAX_VALUE - 1;
            assertTrue(seen.stream().allMatch(point -> point.y() == expectedY
                    && Math.abs((long) point.x() - anchor.x()) <= 2
                    && Math.abs((long) point.z() - anchor.z()) <= 2));
            if (anchor.equals(limits.min())) {
                assertEquals(new BlockPoint(Integer.MIN_VALUE, expectedY, Integer.MIN_VALUE), seen.getFirst());
                assertEquals(new BlockPoint(Integer.MIN_VALUE + 2, expectedY, Integer.MIN_VALUE + 2), seen.getLast());
            } else {
                assertEquals(new BlockPoint(Integer.MAX_VALUE - 2, expectedY, Integer.MAX_VALUE - 2), seen.getFirst());
                assertEquals(new BlockPoint(Integer.MAX_VALUE, expectedY, Integer.MAX_VALUE), seen.getLast());
            }
        }
    }

    @Test
    void invalidScopeAndNullContractsDoNotProbe() {
        assertTrue(CitizenSpawnSearch.find(TERRITORY, new BlockPoint(17, 64, 0), point -> {
            throw new AssertionError("Outside scope");
        }).isErrAnd(CitizenSpawnSearch.Failure.ANCHOR_OUTSIDE::equals));
        assertThrows(NullPointerException.class, () -> CitizenSpawnSearch.find(null, ANCHOR, point -> BLOCKED));
        assertThrows(NullPointerException.class, () -> CitizenSpawnSearch.find(TERRITORY, null, point -> BLOCKED));
        assertThrows(NullPointerException.class, () -> CitizenSpawnSearch.find(TERRITORY, ANCHOR, null));
        assertThrows(NullPointerException.class, () -> CitizenSpawnSearch.find(TERRITORY, ANCHOR, point -> null));
    }

    @Test
    void completeLocalFoundingSurveyNeverEntersExtendedSearch() {
        var seen = new ArrayList<BlockPoint>();
        var report = CitizenSpawnSearch.surveyFounding(TERRITORY, ANCHOR, 4, feet -> {
            assertTrue(CitizenSpawnSearch.withinRecovery(ANCHOR, feet));
            seen.add(feet);
            return CANDIDATE;
        }).ok().toOptional().orElseThrow();
        assertEquals(4, seen.size());
        assertEquals(seen, report.candidates());
        assertEquals(4, report.candidates().stream().distinct().count());
        assertFalse(report.incomplete());
    }
}
