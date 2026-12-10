package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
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
            return terrain(point);
        }).isOk());
        assertEquals(ShelterSiteSearch.MAX_READS_PER_SITE, maximum.get());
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
}
