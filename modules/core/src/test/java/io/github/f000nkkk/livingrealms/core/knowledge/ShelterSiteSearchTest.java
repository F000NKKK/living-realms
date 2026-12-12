package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterSiteSearch.Observation.*;
import static org.junit.jupiter.api.Assertions.*;

final class ShelterSiteSearchTest {

    private static final BlockPoint FIRST = new BlockPoint(0, 64, 0);
    private static final BlockPoint SECOND = new BlockPoint(12, 64, 0);
    private static final Cuboid PLOT = new Cuboid(new BlockPoint(-1, 63, -1), new BlockPoint(30, 70, 20));

    private static ShelterSiteSearch.Observation terrain(BlockPoint p) {
        return p.y() == 63 || (p.y() == 64 && p.z() == -1) ? SUPPORT : CLEAR;
    }

    private static ShelterSiteSearch.Reader modified(Map<BlockPoint, ShelterSiteSearch.Observation> overrides) {
        return point -> overrides.getOrDefault(point, terrain(point));
    }

    @Test
    void checksEveryCellFoundationAndOutsideLandingExactlyOnce() {
        var reads = new HashSet<BlockPoint>();
        var plan = ShelterSiteSearch.find(List.of(FIRST, SECOND), 5, 5, 3, PLOT, point -> {
            assertTrue(PLOT.contains(point));
            assertTrue(reads.add(point), "duplicate read " + point);
            return terrain(point);
        }).ok().toOptional().orElseThrow();
        assertEquals(FIRST, plan.bounds().min());
        assertEquals(125 + 25 + 3, reads.size());
        for (int i = 0; i < plan.cellCount(); i++) {
            var point = plan.positionAt(i);
            assertTrue(reads.contains(point));
            if (plan.roleAt(i) == ShelterPlan.Role.FLOOR) {
                assertTrue(reads.contains(new BlockPoint(point.x(), point.y()-1, point.z())));
            }
        }
        for (int y = 64; y <= 66; y++) assertTrue(reads.contains(new BlockPoint(2,y,-1)));
        var maximum = new AtomicInteger();
        assertTrue(ShelterSiteSearch.find(List.of(FIRST),11,11,5,PLOT,point -> {
            maximum.incrementAndGet();
            return point.y() == 63 ? SUPPORT : CLEAR;
        }).isOk());
        assertEquals(ShelterSiteSearch.MAX_READS_PER_SITE, maximum.get());
    }

    @Test
    void acceptsNaturalGroundOneStepBelowTheDoorWithoutAnExtraLandingBlock() {
        var terrain = new HashSet<BlockPoint>();
        var inspected = ShelterSiteSearch.find(List.of(FIRST), 5, 5, 3, PLOT, point -> {
            assertTrue(PLOT.contains(point));
            assertTrue(terrain.add(point));
            return point.y() == 63 ? SUPPORT : CLEAR;
        });
        assertTrue(inspected.isOk(), inspected.toString());
        assertEquals(125 + 25 + 4, terrain.size());
        for (int y = 63; y <= 66; y++) assertTrue(terrain.contains(new BlockPoint(2, y, -1)));

        var entrance = new BlockPoint(2, 64, -1);
        for (var point : List.of(new BlockPoint(2, 63, -1), new BlockPoint(2, 66, -1))) {
            for (var observation : List.of(BLOCKED, UNAVAILABLE)) {
                var invalid = modified(Map.of(entrance, CLEAR, point, observation));
                var failure = observation == UNAVAILABLE ? ShelterSiteSearch.Failure.INCOMPLETE
                        : ShelterSiteSearch.Failure.NO_SITE;
                assertTrue(ShelterSiteSearch.find(List.of(FIRST), 5, 5, 3, PLOT, invalid)
                        .isErrAnd(failure::equals));
            }
        }
        assertTrue(ShelterSiteSearch.find(List.of(FIRST), 5, 5, 3, PLOT,
                modified(Map.of(entrance, CLEAR, new BlockPoint(2, 63, -1), CLEAR)))
                .isErrAnd(ShelterSiteSearch.Failure.NO_SITE::equals));
    }

    @Test
    void selectedTerraceKeepsAuthoredFootprintAndUsesASupportedFloor() {
        var mixed = new Cuboid(FIRST, new BlockPoint(4, 66, 4));
        var reads = new AtomicInteger();
        var plan = ShelterSiteSearch.findSelectedTerrace(mixed, 5, 5, 3, PLOT, point -> {
            assertTrue(PLOT.contains(point));
            reads.incrementAndGet();
            return terrain(point);
        }).ok().toOptional().orElseThrow();
        assertEquals(FIRST, plan.bounds().min());
        assertEquals(new BlockPoint(4, 68, 4), plan.bounds().max());
        assertTrue(reads.get() <= 4 * ShelterSiteSearch.MAX_READS_PER_SITE);

        var flat = new Cuboid(FIRST, new BlockPoint(4, 64, 4));
        var onGround = ShelterSiteSearch.findSelectedTerrace(flat, 5, 5, 3, PLOT,
                point -> point.y() == FIRST.y() ? SUPPORT : CLEAR)
                .ok().toOptional().orElseThrow();
        assertEquals(new BlockPoint(0, 65, 0), onGround.bounds().min());
        assertEquals(FIRST, ShelterSiteSearch.findSelectedTerrace(flat, 5, 5, 3, PLOT,
                ShelterSiteSearchTest::terrain).ok().toOptional().orElseThrow().bounds().min());
    }

    @Test
    void selectedTerraceDoesNotFillAnUnsupportedCornerOrTreatMissingChunksAsEmpty() {
        var mixed = new Cuboid(FIRST, new BlockPoint(4, 66, 4));
        var foundation = new BlockPoint(4, 63, 4);
        assertTrue(ShelterSiteSearch.findSelectedTerrace(mixed, 5, 5, 3, PLOT,
                modified(Map.of(foundation, CLEAR))).isErrAnd(ShelterSiteSearch.Failure.NO_SITE::equals));
        assertTrue(ShelterSiteSearch.findSelectedTerrace(mixed, 5, 5, 3, PLOT,
                modified(Map.of(foundation, UNAVAILABLE))).isErrAnd(ShelterSiteSearch.Failure.INCOMPLETE::equals));
        var barrier = new BlockPoint(2, 65, 2);
        assertTrue(ShelterSiteSearch.findSelectedTerrace(mixed, 5, 5, 3, PLOT,
                modified(Map.of(barrier, BLOCKED))).isErrAnd(ShelterSiteSearch.Failure.NO_SITE::equals));
    }

    @Test
    void selectedTerraceRejectsLargeReliefOrWrongDimensionsBeforeReadingTerrain() {
        ShelterSiteSearch.Reader never = point -> fail("invalid selection read terrain");
        for (var corner : List.of(new BlockPoint(4, 68, 4), new BlockPoint(5, 64, 4),
                new BlockPoint(4, 64, 5), new BlockPoint(4, Integer.MAX_VALUE, 4))) {
            var selection = new Cuboid(FIRST, corner);
            assertTrue(ShelterSiteSearch.findSelectedTerrace(selection, 5, 5, 3, PLOT, never)
                    .isErrAnd(ShelterSiteSearch.Failure.INVALID_CANDIDATES::equals));
        }
        var highCorner = new BlockPoint(1, Integer.MAX_VALUE, 1);
        var high = new Cuboid(highCorner, new BlockPoint(5, Integer.MAX_VALUE, 5));
        assertTrue(ShelterSiteSearch.findSelectedTerrace(high, 5, 5, 3, PLOT, never)
                .isErrAnd(ShelterSiteSearch.Failure.NO_SITE::equals));
    }

    @Test
    void anyBadCellRejectsAndUnavailableNeverBecomesClear() {
        var bad = List.of(new BlockPoint(0,63,0), new BlockPoint(4,63,4),
                new BlockPoint(0,64,0), new BlockPoint(2,65,2), new BlockPoint(4,68,4),
                new BlockPoint(2,64,-1), new BlockPoint(2,65,-1), new BlockPoint(2,66,-1));
        for (var point : bad) {
            for (var observation : List.of(BLOCKED, UNAVAILABLE)) {
                var expected = observation == UNAVAILABLE ? ShelterSiteSearch.Failure.INCOMPLETE
                        : ShelterSiteSearch.Failure.NO_SITE;
                assertEquals(expected, ShelterSiteSearch.find(List.of(FIRST),5,5,3,PLOT,
                        modified(Map.of(point, observation))).err().toOptional().orElseThrow());
                var later = ShelterSiteSearch.find(List.of(FIRST,SECOND),5,5,3,PLOT,
                        modified(Map.of(point, observation))).ok().toOptional().orElseThrow();
                assertEquals(SECOND, later.bounds().min());
            }
        }
        assertEquals(ShelterSiteSearch.Failure.INCOMPLETE, ShelterSiteSearch.find(List.of(FIRST, SECOND),5,5,3,PLOT,
                modified(Map.of(new BlockPoint(0,63,0), UNAVAILABLE, new BlockPoint(12,63,0), BLOCKED)))
                .err().toOptional().orElseThrow());
        assertTrue(ShelterSiteSearch.find(List.of(FIRST),5,5,3,PLOT, modified(Map.of(new BlockPoint(0,63,0),CLEAR))).isErr());
        assertTrue(ShelterSiteSearch.find(List.of(FIRST),5,5,3,PLOT, modified(Map.of(new BlockPoint(2,65,2),SUPPORT))).isErr());
    }

    @Test
    void invalidGeometryAndCandidateLimitsNeverReadWorld() {
        ShelterSiteSearch.Reader never = point -> { throw new AssertionError("Unexpected read: " + point); };
        assertEquals(ShelterSiteSearch.Failure.INVALID_CANDIDATES,
                ShelterSiteSearch.find(List.of(),5,5,3,PLOT,never).err().toOptional().orElseThrow());
        assertEquals(ShelterSiteSearch.Failure.INVALID_CANDIDATES,
                ShelterSiteSearch.find(java.util.Collections.nCopies(17,FIRST),5,5,3,PLOT,never).err().toOptional().orElseThrow());
        assertEquals(ShelterSiteSearch.Failure.INVALID_SIZE,
                ShelterSiteSearch.find(List.of(FIRST),4,5,3,PLOT,never).err().toOptional().orElseThrow());
        for (var point : List.of(new BlockPoint(31,64,0),new BlockPoint(0,63,0),new BlockPoint(0,64,-1))) {
            assertEquals(ShelterSiteSearch.Failure.NO_SITE,
                    ShelterSiteSearch.find(List.of(point),5,5,3,PLOT,never).err().toOptional().orElseThrow());
        }
        var reads = new AtomicInteger();
        var origins = new ArrayList<BlockPoint>();
        for (int i = 0; i < ShelterSiteSearch.MAX_CANDIDATES; i++) origins.add(FIRST);
        assertEquals(ShelterSiteSearch.Failure.NO_SITE,
                ShelterSiteSearch.find(origins,5,5,3,PLOT,p -> {reads.incrementAndGet();return BLOCKED;})
                        .err().toOptional().orElseThrow());
        assertEquals(ShelterSiteSearch.MAX_CANDIDATES, reads.get());
        assertThrows(NullPointerException.class, () -> ShelterSiteSearch.find(null,5,5,3,PLOT,never));
        assertThrows(NullPointerException.class, () -> ShelterSiteSearch.find(List.of(FIRST),5,5,3,null,never));
        assertThrows(NullPointerException.class, () -> ShelterSiteSearch.find(List.of(FIRST),5,5,3,PLOT,null));
        assertThrows(NullPointerException.class, () -> ShelterSiteSearch.find(List.of(FIRST),5,5,3,PLOT,p -> null));
    }
    @Test
    void reservationRecheckNeverAcceptsUnsupportedOrUnloadedFoundation() {
        var shape = ShelterPlan.create(FIRST, 5, 5, 3, PLOT).ok().toOptional().orElseThrow();
        var shelter = materialized(shape);
        var cells = new HashSet<BlockPoint>();
        assertTrue(ShelterSiteSearch.checkFoundation(shelter, PLOT, cell -> {
            assertEquals(63, cell.y());
            assertTrue(cells.add(cell));
            return SUPPORT;
        }).isOk());
        assertEquals(25, cells.size());
        var corner = new BlockPoint(4, 63, 4);
        for (var observation : List.of(CLEAR, CLEARABLE, BLOCKED, UNAVAILABLE)) {
            var refusal = ShelterSiteSearch.checkFoundation(shelter, PLOT, modified(Map.of(corner, observation)));
            assertTrue(refusal.isErrAnd((observation == UNAVAILABLE ? ShelterSiteSearch.Failure.INCOMPLETE
                    : ShelterSiteSearch.Failure.NO_SITE)::equals));
        }
        assertTrue(ShelterSiteSearch.checkFoundation(shelter, shape.bounds(),
                point -> fail("support outside the authorized plot must not be read")).isErr());
    }

    @Test
    void foundationRecheckRejectsBothOutsideFootprintCornersBeforeTerrainReads() {
        var shape = ShelterPlan.create(FIRST, 5, 5, 3, PLOT).ok().toOptional().orElseThrow();
        var shelter = materialized(shape);
        for (var clipped : List.of(
                new Cuboid(new BlockPoint(1, 63, -1), PLOT.max()),
                new Cuboid(PLOT.min(), new BlockPoint(3, 70, 20)))) {
            assertTrue(ShelterSiteSearch.checkFoundation(shelter, clipped,
                    point -> fail("outside footprint must not read terrain"))
                    .isErrAnd(ShelterSiteSearch.Failure.NO_SITE::equals));
        }
    }

    @Test
    void reservationRecheckHandlesTheMaximumHorizontalCoordinateWithoutOverflow() {
        var floor = new BlockPoint(Integer.MAX_VALUE - 4, 64, Integer.MAX_VALUE - 4);
        var plot = new Cuboid(new BlockPoint(floor.x(), 63, floor.z()),
                new BlockPoint(Integer.MAX_VALUE, 68, Integer.MAX_VALUE));
        var shape = ShelterPlan.create(floor, 5, 5, 3, plot).ok().toOptional().orElseThrow();
        var visits = new AtomicInteger();
        assertTrue(ShelterSiteSearch.checkFoundation(materialized(shape), plot, cell -> {
            assertTrue(plot.contains(cell));
            assertTrue(visits.incrementAndGet() <= 25);
            return SUPPORT;
        }).isOk());
        assertEquals(25, visits.get());
    }

    private static MaterializedShelter materialized(ShelterPlan shape) {
        var family = new NamespacedId("livingrealms", "test/foundation");
        var pref = new MaterializedShelter.Preference(family, Set.of());
        var tags = Set.of(
                new NamespacedId("livingrealms", "construction/floor"),
                new NamespacedId("livingrealms", "construction/wall"),
                new NamespacedId("livingrealms", "construction/roof"));
        var stone = new NamespacedId("minecraft", "cobblestone");
        return MaterializedShelter.create(shape, pref, pref, pref,
                List.of(new ConstructionPalette.Candidate(stone, family, tags, 96, true))).ok().toOptional().orElseThrow();
    }
}
