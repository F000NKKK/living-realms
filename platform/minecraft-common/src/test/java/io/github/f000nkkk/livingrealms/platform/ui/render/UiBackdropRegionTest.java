package io.github.f000nkkk.livingrealms.platform.ui.render;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class UiBackdropRegionTest {
    private record Quad(int left,int top,int right,int bottom,float u0,float u1,float v0,float v1,int argb) {}

    private static List<Quad> emit(int x,int y,int w,int h,int radius,int alpha,int vw,int vh,boolean flip) {
        var quads = new ArrayList<Quad>();
        UiBackdropRegion.emit(x,y,w,h,radius,alpha,vw,vh,flip,
                (l,t,r,b,u0,u1,v0,v1,c) -> quads.add(new Quad(l,t,r,b,u0,u1,v0,v1,c)));
        return quads;
    }

    @Test
    void clippingPreservesSceneCoordinatesAndSupportsBothTextureOrientations() {
        assertEquals(List.of(new Quad(0,0,30,25,0f,.3f,0f,.5f,0x80FFFFFF)),
                emit(-10,-5,40,30,0,128,100,50,false));
        assertEquals(List.of(new Quad(0,0,30,25,0f,.3f,1f,.5f,0x80FFFFFF)),
                emit(-10,-5,40,30,0,128,100,50,true));
        assertEquals(List.of(new Quad(90,40,100,50,.9f,1f,.8f,1f,0xFFFFFFFF)),
                emit(90,40,20,20,0,255,100,50,false));
        assertTrue(emit(100,0,1,1,0,255,100,50,false).isEmpty());
        assertTrue(emit(0,50,1,1,0,255,100,50,false).isEmpty());
        assertTrue(emit(-1,0,1,1,0,255,100,50,false).isEmpty());
        assertTrue(emit(0,-1,1,1,0,255,100,50,false).isEmpty());
    }

    @Test
    void roundedQuadsDoNotTouchTheUncoveredWorldOrOverlap() {
        var covered = new int[30][50];
        for (var q : emit(10,5,20,20,9,255,50,30,false)) {
            assertTrue(q.left >= 10 && q.right <= 30 && q.top >= 5 && q.bottom <= 25);
            assertEquals((float)q.left/50,q.u0);
            assertEquals((float)q.right/50,q.u1);
            assertEquals((float)q.top/30,q.v0);
            assertEquals((float)q.bottom/30,q.v1);
            for (int y=q.top;y<q.bottom;y++) {
                for (int x=q.left;x<q.right;x++) {
                    assertEquals(0,covered[y][x]);
                    covered[y][x]=q.argb >>> 24;
                }
            }
        }
        assertEquals(0,covered[5][10]);
        assertEquals(255,covered[15][20]);
        assertEquals(0,covered[0][0]);
        assertEquals(0,covered[25][30]);
        assertTrue(covered[5][15] > 0 && covered[5][15] < 255);
    }

    @Test
    void rejectsUnavailableViewportAndInvalidOpacity() {
        assertTrue(emit(0,0,1,1,0,255,0,1,false).isEmpty());
        assertTrue(emit(0,0,1,1,0,255,1,0,false).isEmpty());
        assertTrue(emit(0,0,0,1,0,255,1,1,false).isEmpty());
        assertTrue(emit(0,0,1,0,0,255,1,1,false).isEmpty());
        assertTrue(emit(0,0,1,1,0,0,1,1,false).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> emit(0,0,1,1,0,-1,1,1,false));
        assertThrows(IllegalArgumentException.class, () -> emit(0,0,1,1,0,256,1,1,false));
        assertThrows(NullPointerException.class, () -> UiBackdropRegion.emit(0,0,1,1,0,255,1,1,false,null));
    }
}
