package io.github.f000nkkk.livingrealms.platform.ui.render;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.platform.ui.layout.UiRoundedSpans;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class UiBackdropProjectedRegionTest {
    private record Quad(int left, int top, int right, int bottom, int boundLeft, int boundTop,
            int boundRight, int boundBottom, float u0, float u1, float v0, float v1, int argb) {}

    private static List<Quad> emit(int x,int y,int w,int h,int radius,int alpha,int vw,int vh,
            float scale,float tx,float ty) {
        var quads = new ArrayList<Quad>();
        UiBackdropProjectedRegion.emit(x,y,w,h,radius,alpha,vw,vh,scale,tx,ty,
                (l,t,r,b,bl,bt,br,bb,u0,u1,v0,v1,c) -> quads.add(new Quad(l,t,r,b,bl,bt,br,bb,u0,u1,v0,v1,c)));
        return quads;
    }

    @Test
    void admitsOnlyFinitePositiveUniformUprightTransforms() {
        assertTrue(UiBackdropProjectedRegion.supported(1,0,0,1,0,0));
        assertTrue(UiBackdropProjectedRegion.supported(.25f,0,0,.25f,-2.5f,7));
        assertFalse(UiBackdropProjectedRegion.supported(0,0,0,0,0,0));
        assertFalse(UiBackdropProjectedRegion.supported(-1,0,0,-1,0,0));
        assertFalse(UiBackdropProjectedRegion.supported(Float.NaN,0,0,1,0,0));
        assertFalse(UiBackdropProjectedRegion.supported(2,0,0,2,0,0));
        assertFalse(UiBackdropProjectedRegion.supported(Float.POSITIVE_INFINITY,0,0,Float.POSITIVE_INFINITY,0,0));
        assertFalse(UiBackdropProjectedRegion.supported(.5f,0,0,1,0,0));
        assertFalse(UiBackdropProjectedRegion.supported(.5f,.01f,0,.5f,0,0));
        assertFalse(UiBackdropProjectedRegion.supported(.5f,0,.01f,.5f,0,0));
        assertFalse(UiBackdropProjectedRegion.supported(.5f,0,0,.5f,Float.NaN,0));
        assertFalse(UiBackdropProjectedRegion.supported(.5f,0,0,.5f,0,Float.NEGATIVE_INFINITY));
    }

    @Test
    void keepsLocalVerticesAndMapsFractionalEdgesWithoutStretching() {
        assertEquals(List.of(new Quad(3,5,23,15,2,3,13,9,.0225f,.1225f,.065f,.165f,0x80FFFFFF)),
                emit(3,5,20,10,0,128,100,50,.5f,.75f,.75f));
        assertEquals(List.of(new Quad(-10,-5,30,25,0,0,15,13,-.05f,.15f,-.05f,.25f,0xFFFFFFFF)),
                emit(-10,-5,40,30,0,255,100,50,.5f,0,0));
        assertEquals(List.of(new Quad(90,40,110,60,90,40,100,50,.9f,1.1f,.8f,1.2f,0xFFFFFFFF)),
                emit(90,40,20,20,0,255,100,50,1,0,0));
    }

    @Test
    void matchesEveryOriginalRoundedSpanAtAllHudScales() {
        int alpha = 128;
        var local = new ArrayList<Quad>();
        UiRoundedSpans.emit(4,8,40,24,9,0x80FFFFFF,
                (l,t,r,b,c) -> local.add(new Quad(l,t,r,b,0,0,0,0,0,0,0,0,c)));
        for (float scale : new float[]{.25f,.37f,.5f,.75f,1f}) {
            var quads = emit(4,8,40,24,9,alpha,100,80,scale,.5f,.75f);
            assertEquals(local.size(),quads.size());
            for (int i=0;i<local.size();i++) {
                var original = local.get(i);
                var actual = quads.get(i);
                assertEquals(original.left(),actual.left());
                assertEquals(original.top(),actual.top());
                assertEquals(original.right(),actual.right());
                assertEquals(original.bottom(),actual.bottom());
                assertEquals(original.argb(),actual.argb());
                float l = original.left()*scale+.5f;
                float t = original.top()*scale+.75f;
                float r = original.right()*scale+.5f;
                float b = original.bottom()*scale+.75f;
                assertEquals((int)Math.floor(l),actual.boundLeft());
                assertEquals((int)Math.floor(t),actual.boundTop());
                assertEquals((int)Math.ceil(r),actual.boundRight());
                assertEquals((int)Math.ceil(b),actual.boundBottom());
                assertEquals(l/100,actual.u0());
                assertEquals(r/100,actual.u1());
                assertEquals(t/80,actual.v0());
                assertEquals(b/80,actual.v1());
            }
        }
    }

    @Test
    void skipsInvisibleDegenerateAndUnavailableRegions() {
        assertTrue(emit(100,0,1,1,0,255,100,50,1,0,0).isEmpty());
        assertTrue(emit(-1,0,1,1,0,255,100,50,1,0,0).isEmpty());
        assertTrue(emit(0,50,1,1,0,255,100,50,1,0,0).isEmpty());
        assertTrue(emit(0,-1,1,1,0,255,100,50,1,0,0).isEmpty());
        assertTrue(emit(0,0,1,1,0,255,100,50,1,Float.MAX_VALUE,0).isEmpty());
        assertTrue(emit(0,0,1,1,0,255,100,50,1,0,Float.MAX_VALUE).isEmpty());
        assertTrue(emit(0,0,1,1,0,255,100,50,0,0,0).isEmpty());
        assertTrue(emit(0,0,1,1,0,255,0,50,1,0,0).isEmpty());
        assertTrue(emit(0,0,1,1,0,255,100,0,1,0,0).isEmpty());
        assertTrue(emit(0,0,0,1,0,255,100,50,1,0,0).isEmpty());
        assertTrue(emit(0,0,1,0,0,255,100,50,1,0,0).isEmpty());
        assertTrue(emit(0,0,1,1,0,0,100,50,1,0,0).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> emit(0,0,1,1,0,-1,100,50,1,0,0));
        assertThrows(IllegalArgumentException.class, () -> emit(0,0,1,1,0,256,100,50,1,0,0));
        assertThrows(NullPointerException.class, () -> UiBackdropProjectedRegion.emit(0,0,1,1,0,255,100,50,1,0,0,null));
    }
}
