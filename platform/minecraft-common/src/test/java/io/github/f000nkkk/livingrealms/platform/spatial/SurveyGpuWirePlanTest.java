package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SurveyGpuWirePlanTest {

    private static final int MATRIX_BYTES = SurveyGpuWirePlan.MATRIX_BYTES;

    private static ByteBuffer buffer(int bytes) {
        return ByteBuffer.allocate(bytes).order(ByteOrder.nativeOrder());
    }

    @Test
    void instanceRangeAndMatrixLayout() {
        assertEquals(24, SurveyGpuWirePlan.VERTICES_PER_INSTANCE);
        assertEquals(0, SurveyGpuWirePlan.INSTANCE_BINDING);
        assertEquals(1, SurveyGpuWirePlan.INSTANCE_STEP_RATE);
        assertEquals(64, MATRIX_BYTES);
        assertEquals("InstanceOrigin", SurveyGpuWirePlan.POSITION_ATTRIBUTE);
        assertEquals("InstanceColor", SurveyGpuWirePlan.COLOR_ATTRIBUTE);
        assertTrue(SurveyGpuWirePlan.instanceBytes(-1).isErrAnd(SurveyGpuWirePlan.Error.COUNT::equals));
        assertTrue(SurveyGpuWirePlan.instanceBytes(4097).isErrAnd(SurveyGpuWirePlan.Error.COUNT::equals));
        assertTrue(SurveyGpuWirePlan.instanceBytes(0).isOkAnd(bytes -> bytes == 0));
        assertTrue(SurveyGpuWirePlan.instanceBytes(1).isOkAnd(bytes -> bytes == 16));
        assertTrue(SurveyGpuWirePlan.instanceBytes(4096).isOkAnd(bytes -> bytes == 65536));
        var target = buffer(MATRIX_BYTES + 8);
        Arrays.fill(target.array(), (byte) 0x5a);
        target.position(4);
        target.limit(MATRIX_BYTES + 4);
        float[] matrix = new float[SurveyGpuWirePlan.MATRIX_ELEMENTS];
        for (int i = 0; i < matrix.length; i++) {
            matrix[i] = i - 7.5f;
        }
        assertTrue(SurveyGpuWirePlan.writeMatrix(matrix, target).isOk());
        assertEquals(MATRIX_BYTES + 4, target.position());
        assertEquals(MATRIX_BYTES + 4, target.limit());
        assertEquals(ByteOrder.nativeOrder(), target.order());
        for (int i = 0; i < matrix.length; i++) {
            assertEquals(matrix[i], target.getFloat(4 + i * Float.BYTES));
        }
        for (int i = 0; i < 4; i++) {
            assertEquals((byte) 0x5a, target.array()[i]);
            assertEquals((byte) 0x5a, target.array()[MATRIX_BYTES + 4 + i]);
        }
    }

    @Test
    void rejectedMatrixOrTargetLeavesStorageUnchanged() {
        var target = buffer(MATRIX_BYTES);
        Arrays.fill(target.array(), (byte) 0x5a);
        var original = target.array().clone();
        for (float[] matrix : new float[][] {null, new float[15], new float[17]}) {
            assertTrue(SurveyGpuWirePlan.writeMatrix(matrix, target).isErrAnd(SurveyGpuWirePlan.Error.MATRIX::equals));
        }
        float[] matrix = new float[16];
        for (float invalid : new float[] {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            matrix[15] = invalid;
            assertTrue(SurveyGpuWirePlan.writeMatrix(matrix, target).isErrAnd(SurveyGpuWirePlan.Error.MATRIX::equals));
        }
        matrix[15] = 1;
        var opposite = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN;
        for (ByteBuffer invalid : new ByteBuffer[] {null, target.asReadOnlyBuffer(),
                buffer(MATRIX_BYTES).order(opposite), buffer(MATRIX_BYTES - 1)}) {
            assertTrue(SurveyGpuWirePlan.writeMatrix(matrix, invalid).isErrAnd(SurveyGpuWirePlan.Error.TARGET::equals));
        }
        assertEquals(0, target.position());
        assertArrayEquals(original, target.array());
    }
}
