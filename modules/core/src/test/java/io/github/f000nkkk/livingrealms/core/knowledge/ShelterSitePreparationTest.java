package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashSet;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterSiteSearch.Observation.*;
import static org.junit.jupiter.api.Assertions.*;

final class ShelterSitePreparationTest {
    private static final BlockPoint ORIGIN = new BlockPoint(0, 64, 0);
    private static final BlockPoint ENTRANCE = new BlockPoint(2, 65, -1);
    private static final BlockPoint MID = new BlockPoint(2, 65, -2);
    private static final BlockPoint ROAD = new BlockPoint(2, 65, -3);
    private static final Cuboid PLOT = new Cuboid(new BlockPoint(-5, 63, -70), new BlockPoint(20, 72, 20));
    private static final List<BlockPoint> PATH = List.of(ENTRANCE, MID, ROAD);

    private static ShelterSiteSearch.Observation terrain(BlockPoint p) {
        return p.y() == 63 || (p.y() == 64 && p.z() < 0) ? SUPPORT : CLEAR;
    }

    private static ShelterSiteSearch.Reader modified(Map<BlockPoint, ShelterSiteSearch.Observation> overrides) {
        return point -> overrides.getOrDefault(point, terrain(point));
    }

    private static io.github.f000nkkk.livingrealms.foundation.types.Result<ShelterSitePreparation.Proposal, ShelterSitePreparation.Failure>
            prepare(List<BlockPoint> path, ShelterSiteSearch.Reader reader) {
        return ShelterSitePreparation.prepare(ORIGIN, 5, 5, 3, PLOT, path, reader, ROAD::equals);
    }

    @Test
    void clearableNaturalObstaclesAreCountedExactlyOnceWithConnectedPath() {
        var reads = new HashSet<BlockPoint>();
        var overrides = Map.of(new BlockPoint(0, 64, 0), CLEARABLE,
                new BlockPoint(2, 66, -1), CLEARABLE, MID, CLEARABLE,
                new BlockPoint(2, 66, -3), CLEARABLE);
        var path = new ArrayList<>(PATH);
        var proposal = prepare(path, p -> {
            assertTrue(reads.add(p), "duplicate read " + p);
            return overrides.getOrDefault(p, terrain(p));
        }).ok().toOptional().orElseThrow();
        assertEquals(4, proposal.clearanceCount());
        assertEquals(ORIGIN, proposal.shelter().bounds().min());
        assertEquals(PATH, proposal.path());
        assertEquals(125 + 25 + 3 + 6, reads.size());
        path.clear();
        assertEquals(PATH, proposal.path());
        assertThrows(UnsupportedOperationException.class, () -> proposal.path().clear());
        assertEquals(0, prepare(PATH, ShelterSitePreparationTest::terrain).ok().toOptional().orElseThrow().clearanceCount());
    }

    @Test
    void rejectsBlockedAndUnknownSiteOrPathAndUnsafeSupport() {
        for (var point : List.of(new BlockPoint(0,64,0), new BlockPoint(2,66,-1))) {
            assertEquals(ShelterSitePreparation.Failure.SITE_BLOCKED,
                    prepare(PATH, modified(Map.of(point, BLOCKED))).err().toOptional().orElseThrow());
            assertEquals(ShelterSitePreparation.Failure.INCOMPLETE,
                    prepare(PATH, modified(Map.of(point, UNAVAILABLE))).err().toOptional().orElseThrow());
        }
        assertEquals(ShelterSitePreparation.Failure.SITE_BLOCKED,
                prepare(PATH, modified(Map.of(new BlockPoint(0,63,0), CLEARABLE))).err().toOptional().orElseThrow());
        for (var point : List.of(new BlockPoint(2,64,-2), MID, new BlockPoint(2,66,-3))) {
            assertEquals(ShelterSitePreparation.Failure.PATH_BLOCKED,
                    prepare(PATH, modified(Map.of(point,BLOCKED))).err().toOptional().orElseThrow());
            assertEquals(ShelterSitePreparation.Failure.INCOMPLETE,
                    prepare(PATH, modified(Map.of(point,UNAVAILABLE))).err().toOptional().orElseThrow());
        }
        assertEquals(ShelterSitePreparation.Failure.PATH_BLOCKED,
                prepare(PATH, modified(Map.of(new BlockPoint(2,64,-2),CLEARABLE))).err().toOptional().orElseThrow());
        assertTrue(ShelterSiteSearch.find(List.of(ORIGIN),5,5,3,PLOT,
                modified(Map.of(new BlockPoint(0,64,0),CLEARABLE))).isErr(),
                "strict site survey alone must not approve clearing");
    }

    @Test
    void geometryAndConnectionRejectWithoutTerrainReads() {
        ShelterSiteSearch.Reader never = p -> { throw new AssertionError("Unexpected terrain read " + p); };
        for (var path : List.of(List.<BlockPoint>of(), java.util.Collections.nCopies(65,ENTRANCE),
                List.of(ROAD), List.of(ENTRANCE,ENTRANCE),
                List.of(ENTRANCE,new BlockPoint(2,66,-2)),
                List.of(ENTRANCE,new BlockPoint(2,65,-71)),
                List.of(ENTRANCE,new BlockPoint(2,65,0)),
                List.of(ENTRANCE,ROAD))) {
            assertEquals(ShelterSitePreparation.Failure.INVALID_PATH,
                    prepare(path,never).err().toOptional().orElseThrow());
        }
        assertEquals(ShelterSitePreparation.Failure.NO_CONNECTION,
                prepare(List.of(ENTRANCE,MID),never).err().toOptional().orElseThrow());
        for (var origin : List.of(new BlockPoint(21,64,0),new BlockPoint(0,63,0),new BlockPoint(0,64,-70))) {
            assertEquals(ShelterSitePreparation.Failure.INVALID_SITE,
                    ShelterSitePreparation.prepare(origin,5,5,3,PLOT,PATH,never,p->true).err().toOptional().orElseThrow());
        }
        assertThrows(NullPointerException.class,()->prepare(null,never));
        assertThrows(NullPointerException.class,()->prepare(PATH,null));
        assertThrows(NullPointerException.class,()->ShelterSitePreparation.prepare(ORIGIN,5,5,3,PLOT,PATH,never,null));
        assertThrows(NullPointerException.class,()->new ShelterSitePreparation.Proposal(null,PATH,0));
    }

    @Test
    void admitsExactPathCapacityAndSingleConnectedLanding() {
        var path = new ArrayList<BlockPoint>();
        for(int i=1;i<=ShelterSitePreparation.MAX_PATH_CELLS;i++) path.add(new BlockPoint(2,65,-i));
        var result=ShelterSitePreparation.prepare(ORIGIN,5,5,3,PLOT,path,ShelterSitePreparationTest::terrain,
                path.getLast()::equals).ok().toOptional().orElseThrow();
        assertEquals(64,result.path().size());
        assertEquals(0,result.clearanceCount());
        assertTrue(ShelterSitePreparation.prepare(ORIGIN,5,5,3,PLOT,List.of(ENTRANCE),
                ShelterSitePreparationTest::terrain,ENTRANCE::equals).isOk());
    }
}
