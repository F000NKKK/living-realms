package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.VanillaRailGeometry.Shape.*;
import static org.junit.jupiter.api.Assertions.*;

final class VanillaRailGeometryTest {
    private static final BlockPoint C = p(0,64,0);
    private static final BlockPoint N = p(0,64,-1);
    private static final BlockPoint S = p(0,64,1);
    private static final BlockPoint E = p(1,64,0);
    private static final BlockPoint W = p(-1,64,0);

    private static BlockPoint p(int x,int y,int z) { return new BlockPoint(x,y,z); }
    private static BlockPoint up(BlockPoint point) { return p(point.x(),point.y()+1,point.z()); }
    private static BlockPoint down(BlockPoint point) { return p(point.x(),point.y()-1,point.z()); }

    private static List<VanillaRailGeometry.Segment> plan(BlockPoint... points) {
        return VanillaRailGeometry.plan(List.of(points)).ok().toOptional().orElseThrow();
    }

    private static void shape(BlockPoint a, BlockPoint b, VanillaRailGeometry.Shape expected) {
        var route = plan(a,C,b);
        assertEquals(new VanillaRailGeometry.Segment(C,expected),route.get(1));
        assertEquals(route.reversed(),plan(b,C,a));
    }

    @Test
    void all144LocalHeadingPairsAgreeWithFullRouteValidation() {
        int[] dx = {1, -1, 0, 0};
        int[] dz = {0, 0, 1, -1};
        for (int in = 0; in < 12; in++) {
            for (int out = 0; out < 12; out++) {
                var previous = p(-dx[in / 3], 64 - (in % 3 - 1), -dz[in / 3]);
                var next = p(dx[out / 3], 64 + (out % 3 - 1), dz[out / 3]);
                var expected = VanillaRailGeometry.plan(List.of(previous, C, next));
                var local = VanillaRailGeometry.turnShape(previous, C, next);
                assertEquals(expected.isOk(), local != null, "heading pair " + in + "," + out);
                if (expected.isOk()) {
                    assertEquals(expected.ok().toOptional().orElseThrow().get(1).shape(), local);
                }
            }
        }
    }

    @Test
    void allStraightAndCornerShapesAreDirectionIndependent() {
        shape(N,S,NORTH_SOUTH);
        shape(E,W,EAST_WEST);
        shape(S,E,SOUTH_EAST);
        shape(S,W,SOUTH_WEST);
        shape(N,W,NORTH_WEST);
        shape(N,E,NORTH_EAST);
        var route = plan(W,C,E);
        assertEquals(List.of(new VanillaRailGeometry.Segment(W,EAST_WEST),
                new VanillaRailGeometry.Segment(C,EAST_WEST),
                new VanillaRailGeometry.Segment(E,EAST_WEST)),route);
        assertThrows(UnsupportedOperationException.class,route::clear);
    }

    @Test
    void allAscentsAndContinuousSlopes() {
        shape(W,up(E),ASCENDING_EAST);
        shape(E,up(W),ASCENDING_WEST);
        shape(S,up(N),ASCENDING_NORTH);
        shape(N,up(S),ASCENDING_SOUTH);
        shape(down(W),up(E),ASCENDING_EAST);
        shape(down(N),up(S),ASCENDING_SOUTH);
        shape(down(N),down(S),NORTH_SOUTH);
        shape(down(W),E,EAST_WEST);
        for (var direction : List.of(N,S,E,W)) {
            var high=up(direction);
            var result=plan(C,high);
            var expected=direction.equals(N)?ASCENDING_NORTH:direction.equals(S)?ASCENDING_SOUTH:
                    direction.equals(E)?ASCENDING_EAST:ASCENDING_WEST;
            assertEquals(expected,result.getFirst().shape());
            assertEquals(direction.equals(N)||direction.equals(S)?NORTH_SOUTH:EAST_WEST,result.getLast().shape());
            assertEquals(result.reversed(),plan(high,C));
        }
    }

    @Test
    void rejectsImpossibleSlopesAndRetracingColumns() {
        for(var route:List.of(List.of(up(W),C,up(E)),List.of(W,C,up(W)),
                List.of(up(N),C,E),List.of(N,C,up(E)),List.of(down(N),C,E),List.of(N,C,down(E)))) {
            assertEquals(VanillaRailGeometry.Failure.INVALID_SLOPE,
                    VanillaRailGeometry.plan(route).err().toOptional().orElseThrow());
        }
    }

    @Test
    void rejectsInvalidRoutesAndHandlesExactCapacityAndCoordinateLimits() {
        for(var route:List.of(List.<BlockPoint>of(),List.of(C),
                java.util.Collections.nCopies(VanillaRailGeometry.MAX_CELLS+1,C))) {
            assertEquals(VanillaRailGeometry.Failure.INVALID_LENGTH,
                    VanillaRailGeometry.plan(route).err().toOptional().orElseThrow());
        }
        assertEquals(VanillaRailGeometry.Failure.REPEATED_CELL,
                VanillaRailGeometry.plan(List.of(C,E,C)).err().toOptional().orElseThrow());
        for(var end:List.of(p(2,64,0),p(1,64,1),p(1,66,0),p(1,62,0),p(0,65,0))) {
            assertEquals(VanillaRailGeometry.Failure.INVALID_STEP,
                    VanillaRailGeometry.plan(List.of(C,end)).err().toOptional().orElseThrow());
        }
        assertEquals(VanillaRailGeometry.Failure.INVALID_STEP,
                VanillaRailGeometry.plan(List.of(p(Integer.MIN_VALUE,64,0),p(Integer.MAX_VALUE,64,0)))
                        .err().toOptional().orElseThrow());
        assertEquals(VanillaRailGeometry.Failure.INVALID_STEP,
                VanillaRailGeometry.plan(List.of(p(0,Integer.MIN_VALUE,0),p(1,Integer.MAX_VALUE,0)))
                        .err().toOptional().orElseThrow());
        assertEquals(EAST_WEST,plan(p(Integer.MAX_VALUE-1,64,0),p(Integer.MAX_VALUE,64,0)).getFirst().shape());
        var cells=new ArrayList<BlockPoint>();
        for(int i=0;i<VanillaRailGeometry.MAX_CELLS;i++)cells.add(p(i,64,0));
        var result=VanillaRailGeometry.plan(cells).ok().toOptional().orElseThrow();
        assertEquals(cells.size(),result.size());
        for(int i=0;i<cells.size();i++)assertEquals(new VanillaRailGeometry.Segment(cells.get(i),EAST_WEST),result.get(i));
        cells.clear();
        assertEquals(VanillaRailGeometry.MAX_CELLS,result.size());
        assertThrows(NullPointerException.class,()->VanillaRailGeometry.plan(null));
        assertThrows(NullPointerException.class,()->VanillaRailGeometry.plan(Arrays.asList(C,null)));
    }
}
