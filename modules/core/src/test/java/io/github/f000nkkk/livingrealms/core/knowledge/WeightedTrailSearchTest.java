package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.WeightedTrailSearch.*;
import static org.junit.jupiter.api.Assertions.*;

final class WeightedTrailSearchTest {
    private static BlockPoint p(int x, int z) { return new BlockPoint(x,64,z); }
    private static final BlockPoint START = p(0,0);
    private static final Cuboid PLOT = new Cuboid(new BlockPoint(-40,63,-40),new BlockPoint(40,65,40));
    private static final Cuboid EXCLUDED = Cuboid.between(p(0,-2),p(0,-1));
    private static MemoryBudget memory() { return new MemoryBudget(SCRATCH_BYTES); }

    @Test
    void longerCheapRouteBeatsShortExpensiveAndReadsEachCellOnce() {
        var b = memory();
        var seen = new HashSet<BlockPoint>();
        var route = find(PLOT,EXCLUDED,START,b,point -> {
            assertFalse(EXCLUDED.contains(point));
            assertTrue(seen.add(point));
            return point.equals(p(1,0)) ? 100 : 1;
        },p(2,0)::equals).ok().toOptional().orElseThrow();
        assertEquals(List.of(START,p(0,1),p(1,1),p(2,1),p(2,0)),route.cells());
        assertEquals(5,route.cost());
        assertThrows(UnsupportedOperationException.class,()->route.cells().clear());
        assertEquals(0,b.reservedBytes());
        assertEquals(route,find(PLOT,EXCLUDED,START,b,point->point.equals(p(1,0))?100:1,
                p(2,0)::equals).ok().toOptional().orElseThrow());
    }

    @Test
    void improvesEarlierDiscoveredCostAndPrefersShorterEqualCost() {
        var b = memory();
        var costs=Map.of(START,1,p(1,0),9,p(0,1),1,p(1,1),1,p(2,1),1,p(2,0),1);
        var route=find(PLOT,EXCLUDED,START,b,point->costs.getOrDefault(point,BLOCKED),
                p(2,0)::equals).ok().toOptional().orElseThrow();
        assertEquals(5,route.cost());
        assertEquals(5,route.cells().size());
        var tie=find(PLOT,EXCLUDED,START,b,point->point.equals(p(1,0))?3:1,
                p(2,0)::equals).ok().toOptional().orElseThrow();
        assertEquals(List.of(START,p(1,0),p(2,0)),tie.cells());
        assertEquals(5,tie.cost());
        // At one exact layer, a later parent improves the same target state.
        var diamond=Map.of(START,1,p(-1,0),9,p(0,1),1,p(-1,1),1);
        var improved=find(PLOT,EXCLUDED,START,b,point->diamond.getOrDefault(point,BLOCKED),
                p(-1,1)::equals).ok().toOptional().orElseThrow();
        assertEquals(List.of(START,p(0,1),p(-1,1)),improved.cells());
        assertEquals(3,improved.cost());
    }

    @Test
    void exhaustsBoundedWindowAndDistinguishesUnknown() {
        var b=memory();
        var seen=new HashSet<BlockPoint>();
        assertEquals(Failure.NO_ROUTE,find(PLOT,EXCLUDED,START,b,point->{
            assertTrue(seen.add(point));return 1;
        },point->false).err().toOptional().orElseThrow());
        assertEquals(TrailRouteSearch.MAX_CELLS-2,seen.size());
        assertEquals(Failure.INCOMPLETE,find(PLOT,EXCLUDED,START,b,
                point->point.equals(START)?1:point.equals(p(1,0))?UNAVAILABLE:BLOCKED,p(2,0)::equals)
                .err().toOptional().orElseThrow());
        assertEquals(5,find(PLOT,EXCLUDED,START,b,
                point->point.equals(p(1,0))?UNAVAILABLE:1,p(2,0)::equals).ok().toOptional().orElseThrow().cost());
        var small=new Cuboid(new BlockPoint(-1,63,-1),new BlockPoint(1,65,1));
        assertEquals(Failure.NO_ROUTE,find(small,EXCLUDED,START,b,point->{assertTrue(small.contains(point));return 1;},
                point->false).err().toOptional().orElseThrow());
        assertEquals(0,b.reservedBytes());
    }

    @Test
    void exactLengthLimitAndPositiveCostsPreventCycles() {
        var corridor=new ArrayList<BlockPoint>();
        for(int row=0;row<4;row++) {
            for(int col=0;col<16;col++) corridor.add(p(row%2==0?col:15-col,row*2));
            if(row<3) corridor.add(p(row%2==0?15:0,row*2+1));
        }
        var allowed=new HashSet<>(corridor);
        var b=memory();
        var route=find(PLOT,EXCLUDED,START,b,point->allowed.contains(point)?MAX_CELL_COST:BLOCKED,
                corridor.get(63)::equals).ok().toOptional().orElseThrow();
        assertEquals(corridor.subList(0,64),route.cells());
        assertEquals(64*MAX_CELL_COST,route.cost());
        assertEquals(Failure.NO_ROUTE,find(PLOT,EXCLUDED,START,b,point->allowed.contains(point)?1:BLOCKED,
                corridor.get(64)::equals).err().toOptional().orElseThrow());
        assertEquals(0,b.reservedBytes());
    }

    @Test
    void initialChecksMemoryAndCallbackFailures() {
        var b=new MemoryBudget(SCRATCH_BYTES-1);
        for(var start:List.of(p(41,0),new BlockPoint(0,63,0),new BlockPoint(0,65,0),p(0,-1))) {
            assertEquals(Failure.INVALID_START,find(PLOT,EXCLUDED,start,b,
                    point->{throw new AssertionError();},point->false).err().toOptional().orElseThrow());
        }
        assertEquals(Failure.START_BLOCKED,find(PLOT,EXCLUDED,START,b,point->BLOCKED,point->true).err().toOptional().orElseThrow());
        assertEquals(Failure.INCOMPLETE,find(PLOT,EXCLUDED,START,b,point->UNAVAILABLE,point->true).err().toOptional().orElseThrow());
        assertEquals(new Route(List.of(START),7),find(PLOT,EXCLUDED,START,b,point->7,point->true).ok().toOptional().orElseThrow());
        assertEquals(Failure.MEMORY_REFUSED,find(PLOT,EXCLUDED,START,b,point->1,point->false).err().toOptional().orElseThrow());
        assertEquals(0,b.reservedBytes());
        var full=memory();
        for(int invalid:new int[]{-2,MAX_CELL_COST+1}) {
            assertThrows(IllegalArgumentException.class,()->find(PLOT,EXCLUDED,START,full,point->invalid,point->false));
            assertThrows(IllegalArgumentException.class,()->find(PLOT,EXCLUDED,START,full,
                    point->point.equals(START)?1:invalid,point->false));
        }
        assertThrows(IllegalStateException.class,()->find(PLOT,EXCLUDED,START,full,
                point->{if(point.equals(START))return 1;throw new IllegalStateException();},point->false));
        assertEquals(0,full.reservedBytes());
        assertThrows(NullPointerException.class,()->find(null,EXCLUDED,START,full,p->1,p->false));
        assertThrows(NullPointerException.class,()->find(PLOT,null,START,full,p->1,p->false));
        assertThrows(NullPointerException.class,()->find(PLOT,EXCLUDED,null,full,p->1,p->false));
        assertThrows(NullPointerException.class,()->find(PLOT,EXCLUDED,START,null,p->1,p->false));
        assertThrows(NullPointerException.class,()->find(PLOT,EXCLUDED,START,full,null,p->false));
        assertThrows(NullPointerException.class,()->find(PLOT,EXCLUDED,START,full,p->1,null));
    }

    @Test
    void integerExtremesDoNotWrap() {
        var b=memory();
        var world=new Cuboid(new BlockPoint(Integer.MIN_VALUE,63,Integer.MIN_VALUE),
                new BlockPoint(Integer.MAX_VALUE,65,Integer.MAX_VALUE));
        for(int corner:new int[]{Integer.MIN_VALUE,Integer.MAX_VALUE}) {
            var start=p(corner,corner);
            int delta=corner==Integer.MIN_VALUE?1:-1;
            var goal=p(corner+delta,corner);
            assertEquals(new Route(List.of(start,goal),2),find(world,EXCLUDED,start,b,
                    point->1,goal::equals).ok().toOptional().orElseThrow());
        }
        assertEquals(0,b.reservedBytes());
    }
}
