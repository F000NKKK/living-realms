package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.VanillaRailRouteSearch.*;
import static io.github.f000nkkk.livingrealms.core.knowledge.EngineeringRouteSearch.BLOCKED;
import static io.github.f000nkkk.livingrealms.core.knowledge.EngineeringRouteSearch.UNAVAILABLE;
import static org.junit.jupiter.api.Assertions.*;

final class VanillaRailRouteSearchTest {
    private static BlockPoint p(int x,int y,int z) { return new BlockPoint(x,y,z); }
    private static final BlockPoint START = p(0,64,0);
    private static final Cuboid PLOT = new Cuboid(p(-20,0,-20),p(20,100,20));
    private static final Cuboid EXCLUDED = Cuboid.between(p(0,62,-2),p(0,66,-1));
    private record Edge(BlockPoint from, BlockPoint to) {}
    private static MemoryBudget memory() { return new MemoryBudget(SCRATCH_BYTES); }
    private static EngineeringRouteSearch.Reader reader(Map<Edge,Integer> costs) {
        return (from,to)->costs.getOrDefault(new Edge(from,to),BLOCKED);
    }

    @Test
    void rejectsCheapSlopeCurveAndFindsValidAlternative() {
        var b=memory();
        var upper=p(1,65,0);
        var goal=p(1,65,1);
        var south=p(0,64,1);
        var westOfGoal=p(0,65,1);
        var lower=p(1,64,1);
        var costs=Map.of(new Edge(START,START),1,new Edge(START,upper),1,
                new Edge(upper,goal),1,new Edge(START,south),2,new Edge(south,lower),2,
                new Edge(lower,goal),2,new Edge(START,westOfGoal),1);
        // Legal alternative must have a straight ascent after a flat corner.
        var a=p(0,64,2); var c=p(1,64,2); var d=p(2,64,2);
        // Diagonal neighbors are never probed.
        var validGoal=p(3,65,2);
        var routes=new HashMap<>(costs);
        routes.put(new Edge(south,a),2);routes.put(new Edge(a,c),2);
        routes.put(new Edge(c,d),2);routes.put(new Edge(d,validGoal),2);
        // The ascent at d is legal, because the incoming heading is straight.
        var outcome=find(PLOT,EXCLUDED,START,b,reader(routes),
                point->point.equals(goal)||point.equals(validGoal)).ok().toOptional().orElseThrow();
        assertEquals(11,outcome.cost());
        assertEquals(List.of(START,south,a,c,d,validGoal),outcome.segments().stream()
                .map(VanillaRailGeometry.Segment::point).toList());
        assertEquals(VanillaRailGeometry.Shape.ASCENDING_EAST,outcome.segments().get(4).shape());
        assertThrows(UnsupportedOperationException.class,()->outcome.segments().clear());
        assertEquals(0,b.reservedBytes());
    }

    @Test
    void preservesCostlierArrivalWithCompatibleIncomingHeading() {
        var b = memory();
        var east = p(1,64,0);
        var south = p(0,64,1);
        var junction = p(1,64,1);
        var goal = p(2,65,1);
        var costs = Map.of(new Edge(START,START),1,new Edge(START,east),1,
                new Edge(east,junction),1,new Edge(START,south),5,
                new Edge(south,junction),5,new Edge(junction,goal),1);
        var route = find(PLOT,EXCLUDED,START,b,reader(costs),goal::equals).ok().toOptional().orElseThrow();
        assertEquals(12,route.cost());
        assertEquals(List.of(START,south,junction,goal),route.segments().stream()
                .map(VanillaRailGeometry.Segment::point).toList());
        assertEquals(VanillaRailGeometry.Shape.ASCENDING_EAST,route.segments().get(2).shape());
        assertEquals(0,b.reservedBytes());
    }

    @Test
    void costedAlternativesUnknownAndCycleRejection() {
        var b=memory();
        var east=p(1,64,0);var south=p(0,64,1);var corner=p(1,64,1);var goal=p(2,64,0);
        var last=p(2,64,1);
        var costs=Map.of(new Edge(START,START),1,new Edge(START,east),30,new Edge(east,goal),1,
                new Edge(START,south),1,new Edge(south,corner),1,new Edge(corner,last),1,
                new Edge(last,goal),1,new Edge(south,START),1);
        var route=find(PLOT,EXCLUDED,START,b,reader(costs),goal::equals).ok().toOptional().orElseThrow();
        assertEquals(5,route.cost());
        assertEquals(List.of(START,south,corner,last,goal),route.segments().stream()
                .map(VanillaRailGeometry.Segment::point).toList());
        assertEquals(Failure.INCOMPLETE,find(PLOT,EXCLUDED,START,b,
                (f,t)->f.equals(t)?1:t.equals(east)?UNAVAILABLE:BLOCKED,goal::equals).err().toOptional().orElseThrow());
        assertEquals(Failure.NO_ROUTE,find(PLOT,EXCLUDED,START,b,
                reader(Map.of(new Edge(START,START),1,new Edge(START,east),1,new Edge(east,START),1)),
                START::equals).err().toOptional().orElseThrow());
        assertEquals(0,b.reservedBytes());
    }

    @Test
    void cachesDirectedObservationsAcrossDistinctPrefixesAndResetsBetweenSearches() {
        var east = p(1, 64, 0);
        var south = p(0, 64, 1);
        var junction = p(1, 64, 1);
        var exit = p(2, 64, 1);
        var shared = new Edge(junction, exit);
        var costs = new HashMap<>(Map.of(
                new Edge(START, START), 1,
                new Edge(START, east), 1,
                new Edge(START, south), 1,
                new Edge(east, junction), 1,
                new Edge(south, junction), 1));
        var budget = memory();
        assertEquals(512 * 128L + 405L * 12 * Integer.BYTES, SCRATCH_BYTES);
        for (int observed : new int[]{BLOCKED, UNAVAILABLE, 3}) {
            costs.put(shared, observed);
            var reads = new HashMap<Edge, Integer>();
            var result = find(PLOT, EXCLUDED, START, budget, (from, to) -> {
                var edge = new Edge(from, to);
                assertEquals(1, reads.merge(edge, 1, Integer::sum), "Repeated observation: " + edge);
                return costs.getOrDefault(edge, BLOCKED);
            }, point -> false);
            assertEquals(observed == UNAVAILABLE ? Failure.INCOMPLETE : Failure.NO_ROUTE,
                    result.err().toOptional().orElseThrow());
            assertEquals(1, reads.get(shared));
            assertEquals(0, budget.reservedBytes());
            assertEquals(SCRATCH_BYTES, budget.peakBytes());
        }
        // A later search is a new terrain snapshot, not an old cached refusal.
        var route = find(PLOT, EXCLUDED, START, budget, reader(costs), exit::equals)
                .ok().toOptional().orElseThrow();
        assertEquals(6, route.cost());
        assertEquals(exit, route.segments().getLast().point());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void limitIsExplicitAndMemoryIsReleased() {
        var b=memory();
        assertEquals(Failure.SEARCH_LIMIT,find(PLOT,EXCLUDED,START,b,(f,t)->1,point->false)
                .err().toOptional().orElseThrow());
        assertEquals(0,b.reservedBytes());
        assertThrows(IllegalStateException.class,()->find(PLOT,EXCLUDED,START,b,(f,t)->{
            if(f.equals(t))return 1;throw new IllegalStateException();
        },point->false));
        assertEquals(0,b.reservedBytes());
    }

    @Test
    void narrowWindowAndMaximumLength() {
        var b=memory();
        var narrow=new Cuboid(p(0,63,0),p(1,65,0));
        assertEquals(Failure.NO_ROUTE,find(narrow,EXCLUDED,START,b,(f,t)->{
            assertTrue(narrow.contains(t));assertEquals(64,t.y());return 1;
        },point->false).err().toOptional().orElseThrow());
        assertEquals(Failure.NO_ROUTE,find(PLOT,EXCLUDED,START,b,(f,t)->{
            if(f.equals(t))return 1;
            if(f.equals(START)&&t.equals(p(1,64,0)))return 1;
            return f.x()==1&&t.x()==1&&t.y()==64?1:BLOCKED;
        },point->false).err().toOptional().orElseThrow());
        // Directed 32-cell snake, no reversal or elevation at a turn.
        var cells=new ArrayList<BlockPoint>();cells.add(START);
        for(int x=1;x<=4;x++)cells.add(p(x,64,0));
        for(int z=1;z<=4;z++)cells.add(p(4,64,z));
        for(int x=3;x>=-4;x--)cells.add(p(x,64,4));
        for(int z=3;z>=-4;z--)cells.add(p(-4,64,z));
        for(int x=-3;x<=4;x++)cells.add(p(x,64,-4));
        var costs=new HashMap<Edge,Integer>();costs.put(new Edge(START,START),1);
        for(int i=1;i<cells.size();i++)costs.put(new Edge(cells.get(i-1),cells.get(i)),1);
        assertEquals(32,find(PLOT,EXCLUDED,START,b,reader(costs),cells.get(31)::equals)
                .ok().toOptional().orElseThrow().segments().size());
        assertEquals(Failure.NO_ROUTE,find(PLOT,EXCLUDED,START,b,reader(costs),cells.get(32)::equals)
                .err().toOptional().orElseThrow());
        // Each window face is encountered by a forced corridor ending at its boundary.
        for(int d:new int[]{-1,1}) {
            for(boolean xAxis:new boolean[]{false,true}) {
                assertEquals(Failure.NO_ROUTE,find(PLOT,EXCLUDED,START,b,(f,t)->{
                    if(f.equals(t))return 1;
                    return t.y()==64 && (xAxis?t.z()==0:t.x()==1)
                            && (xAxis?t.x()-f.x():t.z()-f.z())==d ? 1:BLOCKED;
                },point->false).err().toOptional().orElseThrow());
            }
        }
        for(int d:new int[]{-1,1}) {
            assertEquals(Failure.NO_ROUTE,find(PLOT,EXCLUDED,START,b,
                    (f,t)->f.equals(t)||t.x()==f.x()+1&&t.y()==f.y()+d?1:BLOCKED,point->false)
                    .err().toOptional().orElseThrow());
        }
        assertEquals(0,b.reservedBytes());
    }

    @Test
    void translatedWindowsAdmitEveryFaceAndNeverReadBeyondIt() {
        var budget = memory();
        // Nonzero coordinates expose accidental absolute-coordinate indexing.
        var start = p(-71, 83, 119);
        var plot = new Cuboid(p(-90, 60, 100), p(-50, 100, 140));
        var excluded = new Cuboid(p(-90, 60, 100), p(-90, 60, 100));
        for (int direction : new int[]{-1, 1}) {
            for (boolean xAxis : new boolean[]{false, true}) {
                for (int slope : new int[]{-1, 0, 1}) {
                    int length = slope == 0 ? HORIZONTAL_RADIUS : VERTICAL_RADIUS;
                    var costs = new HashMap<Edge, Integer>();
                    costs.put(new Edge(start, start), EngineeringRouteSearch.MAX_COST);
                    var path = new ArrayList<BlockPoint>();
                    path.add(start);
                    for (int i = 1; i <= length; i++) {
                        var next = p(start.x() + (xAxis ? direction * i : 0),
                                start.y() + slope * i, start.z() + (xAxis ? 0 : direction * i));
                        costs.put(new Edge(path.getLast(), next), i);
                        path.add(next);
                    }
                    var reads = new HashMap<Edge, Integer>();
                    EngineeringRouteSearch.Reader checked = (from, to) -> {
                        assertTrue(plot.contains(to));
                        assertTrue(Math.abs((long) to.x() - start.x()) <= HORIZONTAL_RADIUS);
                        assertTrue(Math.abs((long) to.y() - start.y()) <= VERTICAL_RADIUS);
                        assertTrue(Math.abs((long) to.z() - start.z()) <= HORIZONTAL_RADIUS);
                        assertEquals(1, reads.merge(new Edge(from, to), 1, Integer::sum));
                        return costs.getOrDefault(new Edge(from, to), BLOCKED);
                    };
                    var route = find(plot, excluded, start, budget, checked, path.getLast()::equals)
                            .ok().toOptional().orElseThrow();
                    assertEquals(path, route.segments().stream().map(VanillaRailGeometry.Segment::point).toList());
                    assertEquals(EngineeringRouteSearch.MAX_COST + length * (length + 1) / 2, route.cost());
                    assertEquals(0, budget.reservedBytes());
                    reads.clear();
                    assertEquals(Failure.NO_ROUTE, find(plot, excluded, start, budget, checked, point -> false)
                            .err().toOptional().orElseThrow());
                    assertEquals(0, budget.reservedBytes());
                }
            }
        }
    }

    @Test
    void exactPlotFacesAreAdmittedExceptVerticalSupportAndHeadroom() {
        var budget = memory();
        var start = p(-11, 64, 13);
        var plot = new Cuboid(p(-12, 63, 12), p(-10, 65, 14));
        var excluded = new Cuboid(p(0, 0, 0), p(0, 0, 0));
        for (var goal : List.of(p(-12, 64, 13), p(-10, 64, 13), p(-11, 64, 12), p(-11, 64, 14))) {
            var route = find(plot, excluded, start, budget, (from, to) -> {
                assertTrue(plot.contains(to));
                assertEquals(64, to.y());
                return from.equals(to) || to.equals(goal) ? 1 : UNAVAILABLE;
            }, goal::equals).ok().toOptional().orElseThrow();
            assertEquals(2, route.cost());
            assertEquals(goal, route.segments().getLast().point());
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void rejectsInvalidInputsAndCostsWithoutLeakingBudget() {
        var b=new MemoryBudget(SCRATCH_BYTES-1);
        for(var start:List.of(p(21,64,0),p(0,0,0),p(0,100,0),p(0,64,-1))) {
            assertEquals(Failure.INVALID_START,find(PLOT,EXCLUDED,start,b,(f,t)->{throw new AssertionError();},
                    point->false).err().toOptional().orElseThrow());
        }
        assertEquals(Failure.START_BLOCKED,find(PLOT,EXCLUDED,START,b,(f,t)->BLOCKED,point->true).err().toOptional().orElseThrow());
        assertEquals(Failure.INCOMPLETE,find(PLOT,EXCLUDED,START,b,(f,t)->UNAVAILABLE,point->true).err().toOptional().orElseThrow());
        assertEquals(Failure.MEMORY_REFUSED,find(PLOT,EXCLUDED,START,b,(f,t)->1,point->false).err().toOptional().orElseThrow());
        var full=memory();
        for(int invalid:new int[]{-2,EngineeringRouteSearch.MAX_COST+1}) {
            assertThrows(IllegalArgumentException.class,()->find(PLOT,EXCLUDED,START,full,(f,t)->invalid,point->false));
            assertThrows(IllegalArgumentException.class,()->find(PLOT,EXCLUDED,START,full,
                    (f,t)->f.equals(t)?1:invalid,point->false));
        }
        assertThrows(NullPointerException.class,()->find(null,EXCLUDED,START,full,(f,t)->1,point->false));
        assertThrows(NullPointerException.class,()->find(PLOT,null,START,full,(f,t)->1,point->false));
        assertThrows(NullPointerException.class,()->find(PLOT,EXCLUDED,null,full,(f,t)->1,point->false));
        assertThrows(NullPointerException.class,()->find(PLOT,EXCLUDED,START,null,(f,t)->1,point->false));
        assertThrows(NullPointerException.class,()->find(PLOT,EXCLUDED,START,full,null,point->false));
        assertThrows(NullPointerException.class,()->find(PLOT,EXCLUDED,START,full,(f,t)->1,null));
        assertEquals(0,full.reservedBytes());
        assertEquals(0,b.reservedBytes());
    }
}
