package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.TrailRouteSearch.Observation.*;
import static org.junit.jupiter.api.Assertions.*;

final class TrailRouteSearchTest {
    private static final BlockPoint START = p(0,0);
    private static final Cuboid PLOT = new Cuboid(new BlockPoint(-40,63,-40),new BlockPoint(40,65,40));
    private static final Cuboid EXCLUDED = Cuboid.between(p(0,-2),p(0,-1));

    private static BlockPoint p(int x,int z) { return new BlockPoint(x,64,z); }
    private static MemoryBudget budget() { return new MemoryBudget(TrailRouteSearch.SCRATCH_BYTES); }

    @Test
    void deterministicDetourAndClearableCellsWithExactPath() {
        var b = budget();
        var seen = new HashSet<BlockPoint>();
        var result = TrailRouteSearch.find(PLOT,EXCLUDED,START,b,point -> {
            assertFalse(EXCLUDED.contains(point));
            assertTrue(seen.add(point));
            return point.equals(p(1,0)) ? BLOCKED : point.equals(p(1,1)) ? CLEARABLE : PASSABLE;
        },p(2,0)::equals).ok().toOptional().orElseThrow();
        assertEquals(List.of(START,p(0,1),p(1,1),p(2,1),p(2,0)),result);
        assertThrows(UnsupportedOperationException.class,()->result.clear());
        assertEquals(0,b.reservedBytes());
    }

    @Test
    void unknownCannotBeTraversedButKnownAlternativeWorks() {
        var b=budget();
        assertEquals(TrailRouteSearch.Failure.INCOMPLETE,TrailRouteSearch.find(PLOT,EXCLUDED,START,b,
                point -> point.equals(START)?PASSABLE:point.equals(p(1,0))?UNAVAILABLE:BLOCKED,p(2,0)::equals)
                .err().toOptional().orElseThrow());
        var route=TrailRouteSearch.find(PLOT,EXCLUDED,START,b,
                point->point.equals(p(1,0))?UNAVAILABLE:PASSABLE,p(2,0)::equals).ok().toOptional().orElseThrow();
        assertEquals(List.of(START,p(0,1),p(1,1),p(2,1),p(2,0)),route);
        assertEquals(0,b.reservedBytes());
    }

    @Test
    void exhaustsWindowAndClipsAllPlotFaces() {
        var seen=new HashSet<BlockPoint>();
        var b=budget();
        assertEquals(TrailRouteSearch.Failure.NO_ROUTE,TrailRouteSearch.find(PLOT,EXCLUDED,START,b,point->{
            assertTrue(seen.add(point));
            assertTrue(Math.abs(point.x())<=16 && Math.abs(point.z())<=16);
            return PASSABLE;
        },point->false).err().toOptional().orElseThrow());
        assertEquals(TrailRouteSearch.MAX_CELLS-2,seen.size());
        var small=new Cuboid(new BlockPoint(-1,63,-1),new BlockPoint(1,65,1));
        assertEquals(TrailRouteSearch.Failure.NO_ROUTE,TrailRouteSearch.find(small,EXCLUDED,START,b,point->{
            assertTrue(small.contains(point));return PASSABLE;
        },point->false).err().toOptional().orElseThrow());
        assertEquals(0,b.reservedBytes());
    }

    @Test
    void exactLengthLimitAndDisconnectedLongCorridor() {
        // Four parallel, alternating rows separated by solid obstacles.
        var corridor=new ArrayList<BlockPoint>();
        for(int row=0;row<4;row++) {
            for(int col=0;col<16;col++) corridor.add(p(row%2==0?col:15-col,row*2));
            if(row<3) corridor.add(p(row%2==0?15:0,row*2+1));
        }
        var allowed=new HashSet<>(corridor);
        var b=budget();
        var limit=corridor.get(63);
        var path=TrailRouteSearch.find(PLOT,EXCLUDED,START,b,point->allowed.contains(point)?PASSABLE:BLOCKED,
                limit::equals).ok().toOptional().orElseThrow();
        assertEquals(corridor.subList(0,64),path);
        assertEquals(TrailRouteSearch.Failure.NO_ROUTE,TrailRouteSearch.find(PLOT,EXCLUDED,START,b,
                point->allowed.contains(point)?PASSABLE:BLOCKED,corridor.get(64)::equals)
                .err().toOptional().orElseThrow());
        assertEquals(0,b.reservedBytes());
    }

    @Test
    void initialChecksAndScratchAdmission() {
        var b=new MemoryBudget(TrailRouteSearch.SCRATCH_BYTES-1);
        for(var start:List.of(p(41,0),new BlockPoint(0,63,0),new BlockPoint(0,65,0),p(0,-1))) {
            assertEquals(TrailRouteSearch.Failure.INVALID_START,TrailRouteSearch.find(PLOT,EXCLUDED,start,b,
                    point->{throw new AssertionError();},point->false).err().toOptional().orElseThrow());
        }
        assertEquals(TrailRouteSearch.Failure.START_BLOCKED,TrailRouteSearch.find(PLOT,EXCLUDED,START,b,
                point->BLOCKED,point->true).err().toOptional().orElseThrow());
        assertEquals(TrailRouteSearch.Failure.INCOMPLETE,TrailRouteSearch.find(PLOT,EXCLUDED,START,b,
                point->UNAVAILABLE,point->true).err().toOptional().orElseThrow());
        assertEquals(List.of(START),TrailRouteSearch.find(PLOT,EXCLUDED,START,b,point->CLEARABLE,
                point->true).ok().toOptional().orElseThrow());
        assertEquals(TrailRouteSearch.Failure.MEMORY_REFUSED,TrailRouteSearch.find(PLOT,EXCLUDED,START,b,
                point->PASSABLE,point->false).err().toOptional().orElseThrow());
        assertEquals(0,b.reservedBytes());
    }

    @Test
    void extremeCoordinatesAndCallbackFailureReleaseMemory() {
        var b=budget();
        var world=new Cuboid(new BlockPoint(Integer.MIN_VALUE,63,Integer.MIN_VALUE),
                new BlockPoint(Integer.MAX_VALUE,65,Integer.MAX_VALUE));
        for(int corner:new int[]{Integer.MIN_VALUE,Integer.MAX_VALUE}) {
            var start=p(corner,corner);
            int delta=corner==Integer.MIN_VALUE?1:-1;
            var goal=p(corner+delta,corner);
            assertEquals(List.of(start,goal),TrailRouteSearch.find(world,EXCLUDED,start,b,
                    point->PASSABLE,goal::equals).ok().toOptional().orElseThrow());
        }
        assertThrows(IllegalStateException.class,()->TrailRouteSearch.find(PLOT,EXCLUDED,START,b,
                point->{if(point.equals(START))return PASSABLE;throw new IllegalStateException();},point->false));
        assertEquals(0,b.reservedBytes());
        assertThrows(NullPointerException.class,()->TrailRouteSearch.find(null,EXCLUDED,START,b,point->PASSABLE,point->false));
        assertThrows(NullPointerException.class,()->TrailRouteSearch.find(PLOT,null,START,b,point->PASSABLE,point->false));
        assertThrows(NullPointerException.class,()->TrailRouteSearch.find(PLOT,EXCLUDED,null,b,point->PASSABLE,point->false));
        assertThrows(NullPointerException.class,()->TrailRouteSearch.find(PLOT,EXCLUDED,START,null,point->PASSABLE,point->false));
        assertThrows(NullPointerException.class,()->TrailRouteSearch.find(PLOT,EXCLUDED,START,b,null,point->false));
        assertThrows(NullPointerException.class,()->TrailRouteSearch.find(PLOT,EXCLUDED,START,b,point->PASSABLE,null));
        assertThrows(NullPointerException.class,()->TrailRouteSearch.find(PLOT,EXCLUDED,START,b,point->null,point->false));
        assertThrows(NullPointerException.class,()->TrailRouteSearch.find(PLOT,EXCLUDED,START,b,
                point->point.equals(START)?PASSABLE:null,point->false));
        assertEquals(0,b.reservedBytes());
    }
}
