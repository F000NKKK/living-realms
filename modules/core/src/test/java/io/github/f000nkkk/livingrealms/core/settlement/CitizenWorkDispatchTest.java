package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenWorkDispatchTest {
    private static final UUID HOME = new UUID(0, 100);
    private static final UUID OTHER = new UUID(0, 101);
    private static final BlockPoint GOAL = new BlockPoint(0, 64, 0);
    private static final Cuboid TERRITORY = new Cuboid(new BlockPoint(-8, 63, -8), new BlockPoint(8, 66, 8));
    private static final long ADULT = -25L * CitizenLifeProfile.DAYS_PER_YEAR;

    private static CitizenPosition.State worker(long id, UUID home, BlockPoint point, long birth) {
        return new CitizenPosition.State(new CitizenPopulation.Identity(new UUID(0, id), home),
                some(point), none(), some(new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, birth)));
    }

    private static CitizenPosition.State adult(long id, int x, int z) {
        return worker(id, HOME, new BlockPoint(x, 64, z), ADULT);
    }

    private static CitizenPosition.State skilled(CitizenPosition.State row, CitizenSkills.Trade trade, int xp) {
        return new CitizenPosition.State(row.identity(), row.position(), row.genome(), row.life(),
                row.lineage(), row.restOffset(), some(CitizenSkills.EMPTY.gain(trade, xp)));
    }

    @Test
    void tradePreferenceIsBoundedRelevantAndStable() {
        var trade = CitizenSkills.Trade.BUILDER;
        var novice = adult(1, 1, 0);
        var apprentice = skilled(adult(2, 1, 0), trade, 100);
        var expert = skilled(adult(3, 3, 0), trade, 1500);
        var master = skilled(adult(4, 6, 0), trade, 4095);
        var wrongTrade = skilled(adult(5, 1, 0), CitizenSkills.Trade.MINER, 4095);
        var higherExperience = skilled(adult(6, 3, 0), trade, 2999);
        var equalExpert = skilled(adult(7, 3, 0), trade, 2999);
        var rows = List.of(novice, expert, master, wrongTrade, higherExperience, equalExpert);
        for (var order : List.of(rows, rows.reversed())) {
            assertEquals(higherExperience.identity().citizen(), CitizenWorkDispatch.selectForTrade(
                    HOME, TERRITORY, GOAL, 0, order, id -> false, trade).ok().toOptional().orElseThrow().citizen());
            assertEquals(novice.identity().citizen(), CitizenWorkDispatch.select(
                    HOME, TERRITORY, GOAL, 0, order, id -> false).ok().toOptional().orElseThrow().citizen());
        }
        assertEquals(apprentice.identity().citizen(), CitizenWorkDispatch.selectForTrade(
                HOME, TERRITORY, GOAL, 0, List.of(novice, apprentice), id -> false, trade)
                .ok().toOptional().orElseThrow().citizen());
        assertEquals(novice.identity().citizen(), CitizenWorkDispatch.selectForTrade(
                HOME, TERRITORY, GOAL, 0, List.of(novice, master, wrongTrade), id -> false, trade)
                .ok().toOptional().orElseThrow().citizen());
        var tiedCost = skilled(adult(8, 5, 0), trade, 3000);
        assertEquals(novice.identity().citizen(), CitizenWorkDispatch.selectForTrade(
                HOME, TERRITORY, GOAL, 0, List.of(tiedCost, novice), id -> false, trade)
                .ok().toOptional().orElseThrow().citizen());
        var low = skilled(adult(9, -1, 0), trade, 10);
        var high = skilled(adult(10, 0, 1), trade, 90);
        assertEquals(high.identity().citizen(), CitizenWorkDispatch.selectForTrade(
                HOME, TERRITORY, GOAL, 0, List.of(low, high), id -> false, trade)
                .ok().toOptional().orElseThrow().citizen());
        assertEquals(novice.identity().citizen(), CitizenWorkDispatch.selectForTrade(
                HOME, TERRITORY, GOAL, 0, List.of(expert, novice), expert.identity().citizen()::equals, trade)
                .ok().toOptional().orElseThrow().citizen());
    }

    private static CitizenPosition.State educated(CitizenPosition.State row, CitizenSkills.Trade trade) {
        var evidence = CitizenEducation.EMPTY;
        for (int i = 0; i < 10; i++) evidence = evidence.recordLesson(trade, 10);
        return new CitizenPosition.State(row.identity(), row.position(), row.genome(), row.life(),
                row.lineage(), row.restOffset(), row.skills(), some(evidence));
    }

    @Test
    void graduatePreferenceIsRelevantBoundedAndNeverOverridesEligibility() {
        var trade = CitizenSkills.Trade.BUILDER;
        var experienced = skilled(adult(1, 1, 0), trade, 100);
        var graduate = educated(skilled(adult(2, 1, 0), trade, 100), trade);
        var distant = educated(skilled(adult(3, 3, 0), trade, 100), trade);
        var unrelated = educated(skilled(adult(4, 1, 0), trade, 100), CitizenSkills.Trade.MINER);
        var inconsistent = educated(adult(5, 1, 0), trade);
        var adolescent = educated(skilled(worker(6, HOME, new BlockPoint(1, 64, 0),
                1L - CitizenLifeProfile.ADULT_AGE_DAYS), trade, 100), trade);
        var landing = adult(7, 0, 0);
        for (var order : List.of(List.of(experienced, graduate), List.of(graduate, experienced))) {
            assertEquals(graduate.identity().citizen(), CitizenWorkDispatch.selectForTrade(
                    HOME, TERRITORY, GOAL, 0, order, id -> false, trade).ok().toOptional().orElseThrow().citizen());
            assertEquals(experienced.identity().citizen(), CitizenWorkDispatch.select(
                    HOME, TERRITORY, GOAL, 0, order, id -> false).ok().toOptional().orElseThrow().citizen());
        }
        assertEquals(experienced.identity().citizen(), CitizenWorkDispatch.selectForTrade(
                HOME, TERRITORY, GOAL, 0, List.of(distant, unrelated, inconsistent, adolescent, experienced),
                id -> false, trade).ok().toOptional().orElseThrow().citizen());
        assertEquals(experienced.identity().citizen(), CitizenWorkDispatch.selectForTrade(
                HOME, TERRITORY, GOAL, 0, List.of(graduate, experienced), graduate.identity().citizen()::equals,
                trade).ok().toOptional().orElseThrow().citizen());
        assertEquals(landing.identity().citizen(), CitizenWorkDispatch.inspectLandingForTrade(
                HOME, TERRITORY, GOAL, 0, List.of(graduate, landing), id -> false, trade).ok().toOptional().orElseThrow().citizen());
        var master = skilled(adult(8, 1, 0), trade, 3000);
        assertEquals(master.identity().citizen(), CitizenWorkDispatch.selectForTrade(
                HOME, TERRITORY, GOAL, 0, List.of(graduate, master), id -> false, trade).ok().toOptional().orElseThrow().citizen());
    }

    @Test
    void skilledDispatchPreservesEligibilityAndLandingAuthority() {
        var trade = CitizenSkills.Trade.BUILDER;
        var master = skilled(adult(2, 1, 0), trade, 4095);
        var landing = adult(3, 0, 0);
        var elderly = skilled(worker(4, HOME, new BlockPoint(1, 64, 0), -70L * 365), trade, 4095);
        var foreign = skilled(worker(5, OTHER, new BlockPoint(1, 64, 0), ADULT), trade, 4095);
        var outside = skilled(adult(6, 9, 0), trade, 4095);
        assertEquals(landing.identity().citizen(), CitizenWorkDispatch.inspectLandingForTrade(
                HOME, TERRITORY, GOAL, 0, List.of(master, landing), id -> false, trade)
                .ok().toOptional().orElseThrow().citizen());
        assertTrue(CitizenWorkDispatch.inspectLandingForTrade(HOME, TERRITORY, GOAL, 0,
                List.of(master, landing), landing.identity().citizen()::equals, trade)
                .isErrAnd(CitizenWorkDispatch.Failure.OCCUPIED::equals));
        assertTrue(CitizenWorkDispatch.selectForTrade(HOME, TERRITORY, GOAL, 0,
                List.of(elderly, foreign, outside), id -> false, trade)
                .isErrAnd(CitizenWorkDispatch.Failure.NO_WORKER::equals));
        assertThrows(NullPointerException.class, () -> CitizenWorkDispatch.selectForTrade(
                HOME, TERRITORY, GOAL, 0, List.of(master), id -> false, null));
        assertThrows(NullPointerException.class, () -> CitizenWorkDispatch.inspectLandingForTrade(
                HOME, TERRITORY, GOAL, 0, List.of(master), id -> false, null));
    }

    @Test
    void closestIdleAdultWinsAndTiesAreStableAcrossSnapshotOrder() {
        var farther = adult(1, 4, 4);
        var higher = adult(4, -1, 0);
        var lower = adult(3, 0, 1);
        var another = adult(5, 1, 0);
        for (var rows : List.of(List.of(farther, higher, lower, another), List.of(another, lower, farther, higher))) {
            var assignment = CitizenWorkDispatch.select(HOME, TERRITORY, GOAL, 0, rows, id -> false)
                    .ok().toOptional().orElseThrow();
            assertEquals(lower.identity().citizen(), assignment.citizen());
            assertEquals(CitizenRouteTask.start(lower.position().toOptional().orElseThrow(), GOAL), assignment.route());
        }
        assertEquals(higher.identity().citizen(), CitizenWorkDispatch.select(HOME, TERRITORY, GOAL, 0,
                List.of(lower, higher), lower.identity().citizen()::equals).ok().toOptional().orElseThrow().citizen());
    }

    @Test
    void excludesIncompleteForeignUnderageElderBusyAndOutOfWindowRows() {
        var missingPosition = new CitizenPosition.State(new CitizenPopulation.Identity(new UUID(0, 1), HOME), none());
        var missingLife = new CitizenPosition.State(new CitizenPopulation.Identity(new UUID(0, 2), HOME),
                some(new BlockPoint(1, 64, 0)));
        var rows = List.of(missingPosition, missingLife,
                worker(3, OTHER, new BlockPoint(1, 64, 0), ADULT),
                worker(4, HOME, new BlockPoint(9, 64, 0), ADULT),
                worker(5, HOME, new BlockPoint(1, 65, 0), ADULT),
                worker(6, HOME, new BlockPoint(1, 64, 0), 1),
                worker(7, HOME, new BlockPoint(1, 64, 0), 0),
                worker(8, HOME, new BlockPoint(1, 64, 0), -70L * 365),
                adult(9, 1, 0), adult(10, 5, 0), adult(11, 0, 5));
        assertTrue(CitizenWorkDispatch.select(HOME, TERRITORY, GOAL, 0, rows, new UUID(0, 9)::equals)
                .isErrAnd(CitizenWorkDispatch.Failure.NO_WORKER::equals));
        assertTrue(CitizenWorkDispatch.select(HOME, TERRITORY, GOAL, 0, List.of(), id -> false)
                .isErrAnd(CitizenWorkDispatch.Failure.NO_WORKER::equals));
    }

    @Test
    void rejectsOccupiedAndInvalidGoalsBeforeScheduling() {
        var occupied = worker(1, OTHER, GOAL, 0);
        assertTrue(CitizenWorkDispatch.select(HOME, TERRITORY, GOAL, 0,
                List.of(adult(2, 1, 0), occupied), id -> false)
                .isErrAnd(CitizenWorkDispatch.Failure.OCCUPIED::equals));
        for (var point : List.of(new BlockPoint(9, 64, 0), new BlockPoint(0, 63, 0), new BlockPoint(0, 66, 0))) {
            assertTrue(CitizenWorkDispatch.select(HOME, TERRITORY, point, 0, List.of(), id -> false)
                    .isErrAnd(CitizenWorkDispatch.Failure.OUTSIDE_TERRITORY::equals));
        }
        assertTrue(CitizenWorkDispatch.select(HOME, TERRITORY, GOAL, 0,
                Collections.nCopies(CitizenPopulation.MAX_ADMISSION_ROWS + 1, occupied), id -> false)
                .isErrAnd(CitizenWorkDispatch.Failure.SNAPSHOT_LIMIT::equals));
        assertThrows(IllegalArgumentException.class, () -> CitizenWorkDispatch.select(HOME, TERRITORY, GOAL, -1,
                List.of(), id -> false));
    }

    @Test
    void inspectionUsesTheAvailableAdultAtTheLandingWithoutDispatchingAnother() {
        var placed = adult(1, GOAL.x(), GOAL.z());
        var other = adult(2, 1, 0);
        var picked = CitizenWorkDispatch.inspectLanding(HOME, TERRITORY, GOAL, 0, List.of(other, placed), id -> false)
                .ok().toOptional().orElseThrow();
        assertEquals(placed.identity().citizen(), picked.citizen());
        assertTrue(picked.route().arrived());
        for (var blocker : List.of(placed, worker(3, OTHER, GOAL, ADULT), worker(4, HOME, GOAL, 0))) {
            assertTrue(CitizenWorkDispatch.inspectLanding(HOME, TERRITORY, GOAL, 0, List.of(other, blocker),
                    placed.identity().citizen()::equals).isErrAnd(CitizenWorkDispatch.Failure.OCCUPIED::equals));
        }
        assertTrue(CitizenWorkDispatch.inspectLanding(HOME, TERRITORY, GOAL, 0,
                List.of(placed, adult(5, GOAL.x(), GOAL.z())), id -> false)
                .isErrAnd(CitizenWorkDispatch.Failure.OCCUPIED::equals));
        assertTrue(CitizenWorkDispatch.select(HOME, TERRITORY, GOAL, 0, List.of(placed), id -> false)
                .isErrAnd(CitizenWorkDispatch.Failure.OCCUPIED::equals));
    }

    @Test
    void aResidentOnPartialSupportDoesNotCountAsReadyOnWholeBlockRefuge() {
        var sameBlock = adult(1, GOAL.x(), GOAL.z());
        var raised = new CitizenPosition.State(sameBlock.identity(), sameBlock.position(), sameBlock.genome(),
                sameBlock.life(), sameBlock.lineage(), CitizenPosition.REST_UNITS_PER_BLOCK / 2);
        assertTrue(CitizenWorkDispatch.inspectLanding(HOME, TERRITORY, GOAL, 0,
                List.of(raised, adult(2, 1, 0)), id -> false)
                .isErrAnd(CitizenWorkDispatch.Failure.OCCUPIED::equals));
    }

    @Test
    void admitsExactSearchRadiusOnBothAxesAndComparesDistanceFromTranslatedGoal() {
        int radius = CitizenPathSearch.HORIZONTAL_RADIUS;
        var goal = new BlockPoint(-23, 64, 37);
        var territory = new Cuboid(new BlockPoint(goal.x() - radius - 1, 63, goal.z() - radius - 1),
                new BlockPoint(goal.x() + radius + 1, 66, goal.z() + radius + 1));
        for (int direction : new int[]{-1, 1}) {
            for (boolean xAxis : new boolean[]{false, true}) {
                var boundary = new BlockPoint(goal.x() + (xAxis ? direction * radius : 0), 64,
                        goal.z() + (xAxis ? 0 : direction * radius));
                var outside = new BlockPoint(goal.x() + (xAxis ? direction * (radius + 1) : 0), 64,
                        goal.z() + (xAxis ? 0 : direction * (radius + 1)));
                var eligible = worker(2, HOME, boundary, ADULT);
                var rejected = worker(1, HOME, outside, ADULT);
                var assignment = CitizenWorkDispatch.select(HOME, territory, goal, 0,
                        List.of(rejected, eligible), id -> false).ok().toOptional().orElseThrow();
                assertEquals(eligible.identity().citizen(), assignment.citizen());
                assertEquals(CitizenRouteTask.start(boundary, goal), assignment.route());
                assertTrue(CitizenWorkDispatch.select(HOME, territory, goal, 0, List.of(rejected), id -> false)
                        .isErrAnd(CitizenWorkDispatch.Failure.NO_WORKER::equals));
            }
        }
        var diagonal = worker(1, HOME, new BlockPoint(goal.x() + 2, 64, goal.z() - 2), ADULT);
        var closer = worker(2, HOME, new BlockPoint(goal.x() + 3, 64, goal.z()), ADULT);
        assertEquals(closer.identity().citizen(), CitizenWorkDispatch.select(HOME, territory, goal, 0,
                List.of(diagonal, closer), id -> false).ok().toOptional().orElseThrow().citizen());
    }

    @Test
    void extremeCoordinatesCannotWrapIntoTheLocalSearchWindow() {
        var wide = new Cuboid(new BlockPoint(Integer.MIN_VALUE, 63, Integer.MIN_VALUE),
                new BlockPoint(Integer.MAX_VALUE, 66, Integer.MAX_VALUE));
        var target = new BlockPoint(Integer.MAX_VALUE, 64, Integer.MAX_VALUE);
        var row = worker(1, HOME, new BlockPoint(Integer.MIN_VALUE, 64, Integer.MIN_VALUE), ADULT);
        assertTrue(CitizenWorkDispatch.select(HOME, wide, target, 0, List.of(row), id -> false)
                .isErrAnd(CitizenWorkDispatch.Failure.NO_WORKER::equals));
    }
}
