package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.Arrays;
import java.util.Random;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SurveyFrameTransformTest {
    private static final BlockPoint ZERO = new BlockPoint(0,0,0);
    private static final float[] IDENTITY = {1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1};

    @Test
    void fractionalCameraAtExtremeWorldCoordinates() {
        var anchor = new BlockPoint(Integer.MAX_VALUE, Integer.MIN_VALUE, 100);
        float[] target = new float[16];
        assertTrue(SurveyFrameTransform.compose(IDENTITY, IDENTITY, anchor,
                Integer.MAX_VALUE - 0.25, Integer.MIN_VALUE + 0.5, 99.125, target).isOk());
        float[] expected = IDENTITY.clone();
        expected[12] = 0.25f;
        expected[13] = -0.5f;
        expected[14] = 0.875f;
        assertArrayEquals(expected, target);
        assertTrue(SurveyFrameTransform.compose(IDENTITY, IDENTITY, ZERO,0,0,0,target).isOk());
        assertArrayEquals(IDENTITY,target);
    }

    @Test
    void asymmetricMatricesMatchIndependentVectorTransform() {
        var random = new Random(20261209L);
        var target = new float[16];
        var anchor = new BlockPoint(30_000_000, -64, -30_000_000);
        double cx=anchor.x()+0.125, cy=anchor.y()-0.75, cz=anchor.z()+1.5;
        for (int n=0;n<1000;n++) {
            float[] projection = new float[16];
            float[] view = new float[16];
            for(int i=0;i<16;i++) {
                projection[i]=random.nextInt(-8,9)/8f;
                view[i]=random.nextInt(-8,9)/8f;
            }
            assertTrue(SurveyFrameTransform.compose(projection,view,anchor,cx,cy,cz,target).isOk());
            double[] local={random.nextInt(-16,17),random.nextInt(-16,17),random.nextInt(-16,17),1};
            double[] relative={local[0]+anchor.x()-cx,local[1]+anchor.y()-cy,local[2]+anchor.z()-cz,1};
            double[] expected=multiply(projection,multiply(view,relative));
            assertArrayEquals(expected,multiply(target,local),1e-5);
        }
    }

    private static double[] multiply(float[] matrix,double[] vector) {
        double[] result=new double[4];
        for(int column=0;column<4;column++) {
            for(int row=0;row<4;row++) {
                result[row]+=matrix[column*4+row]*vector[column];
            }
        }
        return result;
    }

    @Test
    void invalidInputAndOverflowNeverWriteTarget() {
        var target=new float[16];
        Arrays.fill(target,42);
        var original=target.clone();
        assertThrows(NullPointerException.class,()->SurveyFrameTransform.compose(IDENTITY,IDENTITY,null,0,0,0,target));
        float[] invalid=IDENTITY.clone();
        invalid[0]=Float.NaN;
        for (float[] matrix:new float[][]{null,new float[15],new float[17],invalid}) {
            assertTrue(SurveyFrameTransform.compose(matrix,IDENTITY,ZERO,0,0,0,target)
                    .isErrAnd(SurveyFrameTransform.Error.MATRIX::equals));
            assertTrue(SurveyFrameTransform.compose(IDENTITY,matrix,ZERO,0,0,0,target)
                    .isErrAnd(SurveyFrameTransform.Error.MATRIX::equals));
        }
        for(double value:new double[]{Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY}) {
            assertTrue(SurveyFrameTransform.compose(IDENTITY,IDENTITY,ZERO,value,0,0,target)
                    .isErrAnd(SurveyFrameTransform.Error.CAMERA::equals));
            assertTrue(SurveyFrameTransform.compose(IDENTITY,IDENTITY,ZERO,0,value,0,target)
                    .isErrAnd(SurveyFrameTransform.Error.CAMERA::equals));
            assertTrue(SurveyFrameTransform.compose(IDENTITY,IDENTITY,ZERO,0,0,value,target)
                    .isErrAnd(SurveyFrameTransform.Error.CAMERA::equals));
        }
        var view=IDENTITY.clone();
        for(float[] output:new float[][]{null,new float[15],new float[17],IDENTITY,view}) {
            assertTrue(SurveyFrameTransform.compose(IDENTITY,view,ZERO,0,0,0,output)
                    .isErrAnd(SurveyFrameTransform.Error.TARGET::equals));
        }
        var huge=IDENTITY.clone();
        huge[0]=Float.MAX_VALUE;
        assertTrue(SurveyFrameTransform.compose(huge,huge,ZERO,0,0,0,target)
                .isErrAnd(SurveyFrameTransform.Error.OVERFLOW::equals));
        assertTrue(SurveyFrameTransform.compose(IDENTITY,IDENTITY,ZERO,Double.MAX_VALUE,0,0,target)
                .isErrAnd(SurveyFrameTransform.Error.OVERFLOW::equals));
        assertArrayEquals(original,target);
        assertArrayEquals(IDENTITY,view);
    }
}
