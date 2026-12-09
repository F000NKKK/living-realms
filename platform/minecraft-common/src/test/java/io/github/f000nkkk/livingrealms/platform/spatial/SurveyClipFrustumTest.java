package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.Random;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SurveyClipFrustumTest {

    private static final double[] IDENTITY = {
        1,0,0,0,
        0,1,0,0,
        0,0,1,0,
        0,0,0,1
    };

    private static SurveyFrustum build(double[] matrix, SurveyClipFrustum.Depth depth) {
        return SurveyClipFrustum.fromRowMajor(0,0,0,matrix,depth).ok().toOptional().orElseThrow();
    }

    @Test
    void identityAndExplicitDepthRange() {
        var symmetric = build(IDENTITY, SurveyClipFrustum.Depth.NEGATIVE_ONE_TO_ONE);
        var zero = build(IDENTITY, SurveyClipFrustum.Depth.ZERO_TO_ONE);
        assertTrue(symmetric.includes(-0.5,-0.5,-0.75,0.5,0.5,-0.25));
        assertFalse(zero.includes(-0.5,-0.5,-0.75,0.5,0.5,-0.25));
        assertTrue(zero.includesBlock(0,0,0));
        assertTrue(zero.includesBlock(0,0,-1));
        assertFalse(zero.includesBlock(0,0,-2));
        for (int[] point : new int[][] {{-3,0,0},{2,0,0},{0,-3,0},{0,2,0},{0,0,2}}) {
            assertFalse(zero.includesBlock(point[0],point[1],point[2]));
        }
        var shifted = SurveyClipFrustum.fromRowMajor(100,-50,20,IDENTITY,
                SurveyClipFrustum.Depth.ZERO_TO_ONE).ok().toOptional().orElseThrow();
        assertTrue(shifted.includesBlock(100,-50,20));
        assertFalse(shifted.includesBlock(0,0,0));
    }

    @Test
    void finitePerspectiveAndReversedDepthMatchIndependentClipOracle() {
        // Positive-Z perspective, near 1, far 5; nonzero offsets expose transposition errors.
        double[] symmetric = {1,0,0.25,0, 0,2,-0.125,0, 0,0,1.5,-2.5, 0,0,1,0};
        double[] zero = {1,0,0.25,0, 0,2,-0.125,0, 0,0,1.25,-1.25, 0,0,1,0};
        double[] reversed = {1,0,0.25,0, 0,2,-0.125,0, 0,0,-0.25,1.25, 0,0,1,0};
        compare(symmetric, SurveyClipFrustum.Depth.NEGATIVE_ONE_TO_ONE);
        compare(zero, SurveyClipFrustum.Depth.ZERO_TO_ONE);
        compare(reversed, SurveyClipFrustum.Depth.ZERO_TO_ONE);
    }

    private static void compare(double[] matrix, SurveyClipFrustum.Depth depth) {
        var frustum = build(matrix,depth);
        var random = new Random(20261209L);
        for (int i=0;i<5000;i++) {
            double x=random.nextInt(-12,13);
            double y=random.nextInt(-12,13);
            double z=random.nextInt(-12,13);
            double xx=x+random.nextInt(1,4);
            double yy=y+random.nextInt(1,4);
            double zz=z+random.nextInt(1,4);
            double[] support = new double[6];
            java.util.Arrays.fill(support,Double.NEGATIVE_INFINITY);
            for(double vx:new double[]{x,xx}) {
                for(double vy:new double[]{y,yy}) {
                    for(double vz:new double[]{z,zz}) {
                        double cx=dot(matrix,0,vx,vy,vz);
                        double cy=dot(matrix,1,vx,vy,vz);
                        double cz=dot(matrix,2,vx,vy,vz);
                        double cw=dot(matrix,3,vx,vy,vz);
                        double[] clip={cw+cx,cw-cx,cw+cy,cw-cy,
                                depth==SurveyClipFrustum.Depth.ZERO_TO_ONE?cz:cw+cz,cw-cz};
                        for(int k=0;k<support.length;k++) {
                            support[k]=Math.max(support[k],clip[k]);
                        }
                    }
                }
            }
            boolean expected=true;
            for(double value:support) {
                if(value<0) {
                    expected=false;
                    break;
                }
            }
            assertEquals(expected,frustum.includes(x,y,z,xx,yy,zz));
        }
    }

    private static double dot(double[] m,int row,double x,double y,double z) {
        int start=row*4;
        return m[start]*x+m[start+1]*y+m[start+2]*z+m[start+3];
    }

    @Test
    void malformedOrDegenerateMatricesAreRejectedAndInputIsNotRetained() {
        var depth=SurveyClipFrustum.Depth.ZERO_TO_ONE;
        assertThrows(NullPointerException.class,()->SurveyClipFrustum.fromRowMajor(0,0,0,IDENTITY,null));
        for (double[] invalid : new double[][] {null,new double[15],new double[17]}) {
            assertTrue(SurveyClipFrustum.fromRowMajor(0,0,0,invalid,depth)
                    .isErrAnd(SurveyClipFrustum.Error.LENGTH::equals));
        }
        for(double invalid:new double[]{Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY}) {
            var matrix=IDENTITY.clone();
            matrix[7]=invalid;
            assertTrue(SurveyClipFrustum.fromRowMajor(0,0,0,matrix,depth)
                    .isErrAnd(SurveyClipFrustum.Error.COEFFICIENT::equals));
        }
        assertTrue(SurveyClipFrustum.fromRowMajor(0,0,0,new double[16],depth)
                .isErrAnd(SurveyClipFrustum.Error.FRUSTUM::equals));
        assertTrue(SurveyClipFrustum.fromRowMajor(Double.NaN,0,0,IDENTITY,depth)
                .isErrAnd(SurveyClipFrustum.Error.FRUSTUM::equals));
        var infiniteFar=new double[]{1,0,0,0,0,1,0,0,0,0,1,-1,0,0,1,0};
        assertTrue(SurveyClipFrustum.fromRowMajor(0,0,0,infiniteFar,depth)
                .isErrAnd(SurveyClipFrustum.Error.FRUSTUM::equals));
        var overflow=IDENTITY.clone();
        overflow[0]=Double.MAX_VALUE;
        overflow[12]=Double.MAX_VALUE;
        assertTrue(SurveyClipFrustum.fromRowMajor(0,0,0,overflow,depth)
                .isErrAnd(SurveyClipFrustum.Error.FRUSTUM::equals));
        var input=IDENTITY.clone();
        var frustum=build(input,depth);
        java.util.Arrays.fill(input,0);
        assertTrue(frustum.includesBlock(0,0,0));
        assertFalse(frustum.includesBlock(3,0,0));
    }
}
