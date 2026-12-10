package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.EngineeringRouteSearch.*;
import static org.junit.jupiter.api.Assertions.*;

final class EngineeringRouteSearchTest {
    private static BlockPoint p(int x,int y,int z) { return new BlockPoint(x,y,z); }
    private static final BlockPoint START = p(0,64,0);
    private static final Cuboid PLOT = new Cuboid(p(-20,0,-20),p(20,100,20));
    private static final Cuboid EXCLUDED = Cuboid.between(p(0,62,-2),p(0,66,-1));
    private static MemoryBudget memory() { return new MemoryBudget(SCRATCH_BYTES); }
    private record Edge(BlockPoint from, BlockPoint to) {}

    @Test
    void choosesAffordableAscentAndDescentOverExpensiveFlatTransition() {
        var b=memory();
        var upper=p(1,65,0);
        var goal=p(2,64,0);
        var costs=Map.of(new Edge(START,START),1,new Edge(START,upper),2,
                new Edge(upper,goal),3,new Edge(START,p(1,64,0)),100,
                new Edge(p(1,64,0),goal),1);
        var seen=new HashSet<Edge>();
        var route=find(PLOT,EXCLUDED,START,b,(from,to)->{
            assertTrue(seen.add(new Edge(from,to)));
            assertFalse(EXCLUDED.contains(to));
            return costs.getOrDefault(new Edge(from,to),BLOCKED);
        },goal::equals).ok().toOptional().orElseThrow();
        assertEquals(new Route(List.of(START,upper,goal),6),route);
        assertThrows(UnsupportedOperationException.class,()->route.cells().clear());
        assertEquals(0,b.reservedBytes());
    }

    @Test
    void directedTransitionsAndBetterPrefixAtSameLength() {
        var b=memory();
        var left=p(-1,64,0);
        var south=p(0,64,1);
        var goal=p(-1,64,1);
        var costs=Map.of(new Edge(START,START),1,new Edge(START,left),8,
                new Edge(START,south),1,new Edge(left,goal),1,new Edge(south,goal),1);
        assertEquals(new Route(List.of(START,south,goal),3),find(PLOT,EXCLUDED,START,b,
                (from,to)->costs.getOrDefault(new Edge(from,to),BLOCKED),goal::equals).ok().toOptional().orElseThrow());
        var direct=p(1,64,0);
        var end=p(2,64,0);
        assertEquals(new Route(List.of(START,direct,end),5),find(PLOT,EXCLUDED,START,b,
                (from,to)->to.equals(direct)?3:to.y()==64?1:BLOCKED,end::equals).ok().toOptional().orElseThrow());
        assertEquals(Failure.INCOMPLETE,find(PLOT,EXCLUDED,START,b,
                (from,to)->from.equals(to)?1:to.equals(direct)?UNAVAILABLE:BLOCKED,end::equals).err().toOptional().orElseThrow());
        assertTrue(find(PLOT,EXCLUDED,START,b,(from,to)->to.equals(direct)?UNAVAILABLE:1,
                end::equals).isOk());
        assertEquals(0,b.reservedBytes());
    }

    @Test
    void checksEveryWindowFaceAndCachesDirectedEdges() {
        var b=memory();
        var seen=new HashSet<Edge>();
        var visited=new HashSet<BlockPoint>();
        assertEquals(Failure.NO_ROUTE,find(PLOT,EXCLUDED,START,b,(from,to)->{
            assertTrue(seen.add(new Edge(from,to)));
            assertFalse(EXCLUDED.contains(to));
            assertTrue(Math.abs(to.x())<=4 && Math.abs(to.z())<=4 && Math.abs(to.y()-64)<=2);
            if(!from.equals(to)) {
                assertEquals(1,Math.abs(to.x()-from.x())+Math.abs(to.z()-from.z()));
                assertTrue(Math.abs(to.y()-from.y())<=1);
            }
            visited.add(to);
            return 1;
        },p0->false).err().toOptional().orElseThrow());
        assertEquals(MAX_CELLS-10,visited.size());
        for(var goal:List.of(p(4,64,0),p(-4,64,0),p(0,64,4),p(1,64,-4),p(2,66,0),p(2,62,0))) {
            var route=find(PLOT,EXCLUDED,START,b,(from,to)->1,goal::equals).ok().toOptional().orElseThrow();
            assertEquals(goal,route.cells().getLast());
        }
        var clipped=new Cuboid(p(-1,63,-1),p(1,65,1));
        assertEquals(Failure.NO_ROUTE,find(clipped,EXCLUDED,START,b,(from,to)->{
            assertTrue(clipped.contains(to));assertEquals(64,to.y());return 1;
        },point->false).err().toOptional().orElseThrow());
        assertEquals(0,b.reservedBytes());
    }

    @Test
    void exactLengthLimitAndMaximumCosts() {
        var corridor=new ArrayList<BlockPoint>();
        corridor.add(START);
        for(int x=1;x<=4;x++)corridor.add(p(x,64,0));
        for(int z=1;z<=4;z++)corridor.add(p(4,64,z));
        for(int x=3;x>=-4;x--)corridor.add(p(x,64,4));
        for(int z=3;z>=-4;z--)corridor.add(p(-4,64,z));
        for(int x=-3;x<=4;x++)corridor.add(p(x,64,-4));
        var allowed=new HashSet<Edge>();
        allowed.add(new Edge(START,START));
        for(int i=1;i<corridor.size();i++)allowed.add(new Edge(corridor.get(i-1),corridor.get(i)));
        Reader reader=(from,to)->allowed.contains(new Edge(from,to))?MAX_COST:BLOCKED;
        var b=memory();
        var route=find(PLOT,EXCLUDED,START,b,reader,corridor.get(31)::equals).ok().toOptional().orElseThrow();
        assertEquals(corridor.subList(0,32),route.cells());
        assertEquals(MAX_COST*MAX_ROUTE_CELLS,route.cost());
        assertEquals(Failure.NO_ROUTE,find(PLOT,EXCLUDED,START,b,reader,corridor.get(32)::equals)
                .err().toOptional().orElseThrow());
        assertEquals(0,b.reservedBytes());
    }

    @Test
    void rejectsInvalidStartMemoryAndInvalidCostsAndReleasesOnFailure() {
        var b=new MemoryBudget(SCRATCH_BYTES-1);
        for(var start:List.of(p(21,64,0),p(0,0,0),p(0,100,0),p(0,64,-1))) {
            assertEquals(Failure.INVALID_START,find(PLOT,EXCLUDED,start,b,
                    (from,to)->{throw new AssertionError();},point->false).err().toOptional().orElseThrow());
        }
        assertEquals(Failure.START_BLOCKED,find(PLOT,EXCLUDED,START,b,(from,to)->BLOCKED,point->true).err().toOptional().orElseThrow());
        assertEquals(Failure.INCOMPLETE,find(PLOT,EXCLUDED,START,b,(from,to)->UNAVAILABLE,point->true).err().toOptional().orElseThrow());
        assertEquals(new Route(List.of(START),7),find(PLOT,EXCLUDED,START,b,(from,to)->7,point->true).ok().toOptional().orElseThrow());
        assertEquals(Failure.MEMORY_REFUSED,find(PLOT,EXCLUDED,START,b,(from,to)->1,point->false).err().toOptional().orElseThrow());
        var full=memory();
        for(int invalid:new int[]{-2,MAX_COST+1}) {
            assertThrows(IllegalArgumentException.class,()->find(PLOT,EXCLUDED,START,full,(from,to)->invalid,point->false));
            assertThrows(IllegalArgumentException.class,()->find(PLOT,EXCLUDED,START,full,
                    (from,to)->from.equals(to)?1:invalid,point->false));
        }
        assertThrows(IllegalStateException.class,()->find(PLOT,EXCLUDED,START,full,
                (from,to)->{if(from.equals(to))return 1;throw new IllegalStateException();},point->false));
        assertEquals(0,full.reservedBytes());
        assertEquals(0,b.reservedBytes());
        assertThrows(NullPointerException.class,()->find(null,EXCLUDED,START,full,(f,t)->1,p0->false));
        assertThrows(NullPointerException.class,()->find(PLOT,null,START,full,(f,t)->1,p0->false));
        assertThrows(NullPointerException.class,()->find(PLOT,EXCLUDED,null,full,(f,t)->1,p0->false));
        assertThrows(NullPointerException.class,()->find(PLOT,EXCLUDED,START,null,(f,t)->1,p0->false));
        assertThrows(NullPointerException.class,()->find(PLOT,EXCLUDED,START,full,null,p0->false));
        assertThrows(NullPointerException.class,()->find(PLOT,EXCLUDED,START,full,(f,t)->1,null));
    }

    @Test
    void integerExtremesDoNotWrap() {
        var b=memory();
        var world=new Cuboid(p(Integer.MIN_VALUE,Integer.MIN_VALUE,Integer.MIN_VALUE),
                p(Integer.MAX_VALUE,Integer.MAX_VALUE,Integer.MAX_VALUE));
        for(int corner:new int[]{Integer.MIN_VALUE,Integer.MAX_VALUE}) {
            int delta=corner==Integer.MIN_VALUE?1:-1;
            var start=p(corner,corner+delta,corner);
            var goal=p(corner+delta,corner+2*delta,corner);
            assertEquals(new Route(List.of(start,goal),2),find(world,EXCLUDED,start,b,(from,to)->1,goal::equals)
                    .ok().toOptional().orElseThrow());
        }
        assertEquals(0,b.reservedBytes());
    }
}
