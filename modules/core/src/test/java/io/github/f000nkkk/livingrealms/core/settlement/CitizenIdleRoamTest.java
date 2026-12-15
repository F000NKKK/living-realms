package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenIdleRoamTest {
    private static final UUID ID = new UUID(0, 0);
    private static final BlockPoint HOME = new BlockPoint(0, 64, 0);
    private static final Cuboid TERRITORY = new Cuboid(new BlockPoint(-32, 0, -32), new BlockPoint(32, 319, 32));

    @Test
    void passiveLifeOutsideTerritoryRequiresAuthenticatedPrivateOwner() {
        for (boolean owner : new boolean[]{false, true}) {
            for (boolean local : new boolean[]{false, true}) {
                for (boolean trusted : new boolean[]{false, true}) {
                    assertEquals(owner && (local || trusted), CitizenIdleRoam.permitsLife(owner, local, trusted));
                }
            }
        }
    }

    @Test
    void ordinaryIdleEligibilityRequiresStableRestAndFreeWorker() {
        assertTrue(CitizenIdleRoam.eligible(0, true, false));
        assertFalse(CitizenIdleRoam.eligible(0, true, true));
        assertFalse(CitizenIdleRoam.eligible(0, false, false));
        assertFalse(CitizenIdleRoam.eligible(1, true, false));
        assertFalse(CitizenIdleRoam.eligible(-1, true, false));
    }

    @Test
    void ageVariesOnlyDaytimeIdlePauseAndChildPeers() {
        for (long tick = 0; tick < 1024; tick += 13) {
            int ordinary = CitizenIdleRoam.pause(ID, tick);
            assertEquals(ordinary * 2, CitizenIdleRoam.pause(ID, tick, CitizenLifeProfile.Stage.INFANT));
            assertEquals(ordinary * 2 / 3, CitizenIdleRoam.pause(ID, tick, CitizenLifeProfile.Stage.CHILD));
            assertEquals(ordinary * 5 / 6, CitizenIdleRoam.pause(ID, tick, CitizenLifeProfile.Stage.ADOLESCENT));
            assertEquals(ordinary, CitizenIdleRoam.pause(ID, tick, CitizenLifeProfile.Stage.ADULT));
            assertEquals(ordinary * 3 / 2, CitizenIdleRoam.pause(ID, tick, CitizenLifeProfile.Stage.ELDER));
        }
        long night = CitizenHomeRest.NIGHT_START;
        for (var stage : CitizenLifeProfile.Stage.values()) {
            assertEquals(CitizenIdleRoam.pause(ID, night), CitizenIdleRoam.pause(ID, night, stage));
            for (var other : CitizenLifeProfile.Stage.values()) {
                assertEquals(stage == CitizenLifeProfile.Stage.CHILD && other == CitizenLifeProfile.Stage.CHILD,
                        CitizenIdleRoam.playPeers(stage, other));
            }
        }
        assertThrows(NullPointerException.class, () -> CitizenIdleRoam.pause(ID, 0, null));
    }

    @Test
    void nativeDaylightOverridesSessionPhaseWithoutChangingMonotonicPause() {
        for (long tick = 13000; tick < 14000; tick += 13) {
            assertEquals(CitizenIdleRoam.pause(ID, tick) * 2,
                    CitizenIdleRoam.pause(ID, tick, CitizenLifeProfile.Stage.INFANT, false));
            assertEquals(CitizenIdleRoam.pause(ID, tick),
                    CitizenIdleRoam.pause(ID, tick, CitizenLifeProfile.Stage.INFANT, true));
        }
        int greetings = 0;
        for (long tick = 13000; tick < 14000; tick++) {
            assertFalse(CitizenIdleRoam.socialTurn(ID, tick, true));
            if (CitizenIdleRoam.socialTurn(ID, tick, false)) greetings++;
        }
        assertTrue(greetings > 100 && greetings < 400);
        assertFalse(CitizenIdleRoam.socialTurn(ID, -1, false));
        assertEquals(CitizenIdleRoam.pause(ID, 0),
                CitizenIdleRoam.pause(ID, 0, CitizenLifeProfile.Stage.CHILD, true));
    }

    @Test
    void socialTurnsAreOccasionalDeterministicAndDaytimeOnly() {
        int count = 0;
        for (long tick = 0; tick < 1024; tick++) {
            boolean social = CitizenIdleRoam.socialTurn(ID, tick);
            assertEquals(social, CitizenIdleRoam.socialTurn(ID, tick));
            if (social) count++;
        }
        assertTrue(count > 128 && count < 384);
        assertFalse(CitizenIdleRoam.socialTurn(ID, -1));
        for (long tick = CitizenHomeRest.NIGHT_START; tick < CitizenHomeRest.NIGHT_END; tick += 17) {
            assertFalse(CitizenIdleRoam.socialTurn(ID, tick));
        }
        assertThrows(NullPointerException.class, () -> CitizenIdleRoam.socialTurn(null, 0));
        assertFalse(CitizenIdleRoam.socialDistance(0.99));
        assertTrue(CitizenIdleRoam.socialDistance(1));
        assertTrue(CitizenIdleRoam.socialDistance(9));
        assertFalse(CitizenIdleRoam.socialDistance(9.01));
        assertFalse(CitizenIdleRoam.socialDistance(Double.NaN));
        assertFalse(CitizenIdleRoam.socialDistance(Double.POSITIVE_INFINITY));
    }

    @Test
    void probesOnlyFourCandidatesAndCanChooseADifferentFirstDirectionOnLaterTurns() {
        var tried = new ArrayList<BlockPoint>();
        assertTrue(CitizenIdleRoam.choose(ID, 0, HOME, HOME, TERRITORY, point -> {
            tried.add(point);
            return false;
        }).isNone());
        assertEquals(Set.of(new BlockPoint(1, 64, 0), new BlockPoint(0, 64, 1),
                new BlockPoint(-1, 64, 0), new BlockPoint(0, 64, -1)), new HashSet<>(tried));
        assertEquals(4, tried.size());
        for (var point : tried) {
            assertEquals(point, CitizenIdleRoam.choose(ID, 0, HOME, HOME, TERRITORY,
                    point::equals).toOptional().orElseThrow());
        }
        var goals = new HashSet<BlockPoint>();
        for (int tick = 0; tick < 128; tick += 4) {
            goals.add(CitizenIdleRoam.choose(ID, tick, HOME, HOME, TERRITORY, p -> true).toOptional().orElseThrow());
        }
        assertEquals(4, goals.size());
    }

    @Test
    void blockedResidentsUseBothFallbackRotationsWithoutExtraProbes() {
        var orders = new HashSet<java.util.List<BlockPoint>>();
        var directions = Set.of(new BlockPoint(1, 64, 0), new BlockPoint(0, 64, 1),
                new BlockPoint(-1, 64, 0), new BlockPoint(0, 64, -1));
        for (long turn = 0; turn < 512; turn += 4) {
            var tried = new ArrayList<BlockPoint>();
            assertTrue(CitizenIdleRoam.choose(ID, turn, HOME, HOME, TERRITORY, point -> {
                tried.add(point);
                return false;
            }).isNone());
            assertEquals(4, tried.size());
            assertEquals(directions, Set.copyOf(tried));
            orders.add(java.util.List.copyOf(tried));

            var repeated = new ArrayList<BlockPoint>();
            CitizenIdleRoam.choose(ID, turn, HOME, HOME, TERRITORY, point -> {
                repeated.add(point);
                return false;
            });
            assertEquals(tried, repeated);

            var accepted = tried.get(1);
            var partial = new ArrayList<BlockPoint>();
            assertEquals(accepted, CitizenIdleRoam.choose(ID, turn, HOME, HOME, TERRITORY, point -> {
                partial.add(point);
                return accepted.equals(point);
            }).toOptional().orElseThrow());
            assertEquals(tried.subList(0, 2), partial);
        }
        assertEquals(8, orders.size());
    }

    @Test
    void clipsAgainstAllTerritoryEdgesBeforeTheProbeAndRejectsAnOutsideStart() {
        var singleton = new Cuboid(HOME, HOME);
        assertTrue(CitizenIdleRoam.choose(ID, 0, HOME, HOME, singleton, p -> {
            fail("must not probe outside territory"); return true;
        }).isNone());
        assertTrue(CitizenIdleRoam.choose(ID, 0, HOME, new BlockPoint(1, 64, 0), singleton, p -> {
            fail("must not probe outside start"); return true;
        }).isNone());
    }

    @Test
    void staysInHomeRadiusAndHandlesCoordinateLimitsWithoutWrapping() {
        int radius = CitizenIdleRoam.HOME_RADIUS;
        var edge = new BlockPoint(radius, 64, 0);
        assertEquals(new BlockPoint(radius - 1, 64, 0), CitizenIdleRoam.choose(ID, 0, HOME, edge, TERRITORY,
                p -> true).toOptional().orElseThrow());
        assertTrue(CitizenIdleRoam.choose(ID, 0, HOME, new BlockPoint(radius + 1, 64, 0), TERRITORY, p -> {
            fail("must not start outside home radius"); return true;
        }).isNone());
        var extreme = new BlockPoint(Integer.MAX_VALUE, 64, Integer.MAX_VALUE);
        var bounds = new Cuboid(new BlockPoint(Integer.MIN_VALUE, 0, Integer.MIN_VALUE), extreme);
        var tried = new ArrayList<BlockPoint>();
        assertTrue(CitizenIdleRoam.choose(ID, 0, extreme, extreme, bounds, p -> {
            tried.add(p); return false;
        }).isNone());
        assertEquals(Set.of(new BlockPoint(Integer.MAX_VALUE - 1, 64, Integer.MAX_VALUE),
                new BlockPoint(Integer.MAX_VALUE, 64, Integer.MAX_VALUE - 1)), Set.copyOf(tried));
    }
    @Test
    void residentsUseVariedBoundedStartPhasesAndRestTimes() {
        var delays = new java.util.HashSet<Integer>();
        var pauses = new java.util.HashSet<Integer>();
        for (int i = 0; i < 128; i++) {
            var resident = new UUID(72L, i);
            int delay = CitizenIdleRoam.startDelay(resident, 200);
            int pause = CitizenIdleRoam.pause(resident, 4000);
            assertTrue(delay >= 1 && delay <= CitizenIdleRoam.MAX_START_DELAY);
            assertTrue(pause >= CitizenIdleRoam.MIN_PAUSE && pause <= CitizenIdleRoam.MAX_PAUSE);
            assertEquals(delay, CitizenIdleRoam.startDelay(resident, 200));
            assertEquals(pause, CitizenIdleRoam.pause(resident, 4000));
            delays.add(delay);
            pauses.add(pause);
        }
        assertTrue(delays.size() >= 12);
        assertTrue(pauses.size() >= 35);
        var resident = new UUID(72L, 15);
        assertTrue(java.util.stream.LongStream.range(200, 220)
                .map(turn -> CitizenIdleRoam.startDelay(resident, turn)).distinct().count() > 5);
        assertTrue(java.util.stream.LongStream.range(100, 120)
                .map(tick -> CitizenIdleRoam.pause(resident, tick)).distinct().count() > 5);
    }

}
