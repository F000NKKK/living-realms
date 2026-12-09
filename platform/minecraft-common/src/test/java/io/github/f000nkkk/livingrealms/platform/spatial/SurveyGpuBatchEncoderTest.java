package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SurveyGpuBatchEncoderTest {

    private static final int STRIDE = SurveyGpuBatchEncoder.STRIDE_BYTES;
    private static final int LIMIT = SurveyRenderInstances.BATCH_LIMIT;
    private static final int WORDS = SurveyRenderInstances.INTS_PER_INSTANCE;
    private static final BlockPoint ZERO = new BlockPoint(0, 0, 0);
    private static final SurveyGpuBatchEncoder.Visibility ALL = (x,y,z) -> true;

    private static ByteBuffer buffer(int bytes) {
        return ByteBuffer.allocate(bytes).order(ByteOrder.nativeOrder());
    }

    private static int encode(int[] source, int count, BlockPoint anchor,
            SurveyGpuBatchEncoder.Visibility visibility, ByteBuffer target) {
        return SurveyGpuBatchEncoder.encode(source,count,anchor,visibility,target).ok().toOptional().orElseThrow();
    }

    @Test
    void exactLayoutCompactionOrderAndUntouchedTail() {
        int[] source = {10,20,30,0x12345678, 11,21,31,0xabcdef01, 12,22,32,0xff70ff36};
        var target = buffer(64);
        Arrays.fill(target.array(), (byte) 0x5a);
        target.position(4);
        target.limit(52);
        int[] calls = {0};
        assertEquals(2, encode(source,3,new BlockPoint(11,21,31),(x,y,z) -> {
            calls[0]++;
            return x != 11;
        },target));
        assertEquals(3,calls[0]);
        assertEquals(36,target.position());
        assertEquals(52,target.limit());
        assertEquals(ByteOrder.nativeOrder(),target.order());
        assertEquals(-1f,target.getFloat(4));
        assertEquals(-1f,target.getFloat(8));
        assertEquals(-1f,target.getFloat(12));
        assertEquals(0x34,Byte.toUnsignedInt(target.get(16)));
        assertEquals(0x56,Byte.toUnsignedInt(target.get(17)));
        assertEquals(0x78,Byte.toUnsignedInt(target.get(18)));
        assertEquals(0x12,Byte.toUnsignedInt(target.get(19)));
        assertEquals(1f,target.getFloat(20));
        assertEquals(1f,target.getFloat(24));
        assertEquals(1f,target.getFloat(28));
        assertEquals(0x70,Byte.toUnsignedInt(target.get(32)));
        assertEquals(0xff,Byte.toUnsignedInt(target.get(33)));
        assertEquals(0x36,Byte.toUnsignedInt(target.get(34)));
        assertEquals(0xff,Byte.toUnsignedInt(target.get(35)));
        for(int i=0;i<4;i++) assertEquals((byte)0x5a,target.array()[i]);
        for(int i=36;i<64;i++) assertEquals((byte)0x5a,target.array()[i]);
    }

    @Test
    void maximumBatchReuseAndEmptyOrFullyRejectedInput() {
        assertEquals(16,STRIDE);
        assertEquals(12,SurveyGpuBatchEncoder.COLOR_OFFSET);
        assertEquals(2048,SurveyGpuBatchEncoder.MAX_BATCH_BYTES);
        int[] source = new int[LIMIT * WORDS];
        for(int i=0;i<LIMIT;i++) {
            source[i*WORDS]=i;
            source[i*WORDS+3]=0xffa0a0a0;
        }
        var target=ByteBuffer.allocateDirect(SurveyGpuBatchEncoder.MAX_BATCH_BYTES).order(ByteOrder.nativeOrder());
        assertEquals(LIMIT,encode(source,LIMIT,ZERO,ALL,target));
        assertEquals(target.capacity(),target.position());
        assertEquals((float)(LIMIT-1),target.getFloat((LIMIT-1)*STRIDE));
        target.clear();
        assertEquals(0,encode(source,LIMIT,ZERO,(x,y,z)->false,target));
        assertEquals(0,target.position());
        assertEquals(0,encode(new int[0],0,ZERO,ALL,target));
        assertEquals(0,target.position());
        assertEquals(1,encode(source,1,ZERO,ALL,target));
        assertEquals(STRIDE,target.position());
    }

    @Test
    void expectedRefusalsNeverWriteOrInvokeVisibility() {
        var target=buffer(2*STRIDE);
        Arrays.fill(target.array(),(byte)0x5a);
        var original=target.array().clone();
        var never=(SurveyGpuBatchEncoder.Visibility)(x,y,z)->{throw new AssertionError("Unexpected visibility");};
        int[] source={0,0,0,0,0,0,0,0};
        for(int count:new int[]{-1,LIMIT+1}) {
            assertTrue(SurveyGpuBatchEncoder.encode(source,count,ZERO,never,target)
                    .isErrAnd(SurveyGpuBatchEncoder.Error.COUNT::equals));
        }
        assertTrue(SurveyGpuBatchEncoder.encode(null,1,ZERO,never,target)
                .isErrAnd(SurveyGpuBatchEncoder.Error.SOURCE::equals));
        assertTrue(SurveyGpuBatchEncoder.encode(new int[3],1,ZERO,never,target)
                .isErrAnd(SurveyGpuBatchEncoder.Error.SOURCE::equals));
        var opposite=ByteOrder.nativeOrder()==ByteOrder.LITTLE_ENDIAN?ByteOrder.BIG_ENDIAN:ByteOrder.LITTLE_ENDIAN;
        for(var invalid:new ByteBuffer[]{null,target.asReadOnlyBuffer(),buffer(STRIDE).order(opposite),buffer(STRIDE-1)}) {
            assertTrue(SurveyGpuBatchEncoder.encode(source,1,ZERO,never,invalid)
                    .isErrAnd(SurveyGpuBatchEncoder.Error.TARGET::equals));
        }
        int out=SurveyGpuBatchEncoder.MAX_LOCAL_OFFSET+1;
        for(int[] invalid:new int[][]{{out,0,0,0},{-out,0,0,0},{0,out,0,0},{0,0,out,0},
                {0,0,0,0,out,0,0,0}}) {
            assertTrue(SurveyGpuBatchEncoder.encode(invalid,invalid.length/WORDS,ZERO,never,target)
                    .isErrAnd(SurveyGpuBatchEncoder.Error.COORDINATE::equals));
        }
        assertArrayEquals(original,target.array());
        assertEquals(0,target.position());
        assertThrows(NullPointerException.class,()->SurveyGpuBatchEncoder.encode(source,1,null,ALL,target));
        assertThrows(NullPointerException.class,()->SurveyGpuBatchEncoder.encode(source,1,ZERO,null,target));
    }

    @Test
    void widenedCoordinatesKeepLocalUnitGeometryExact() {
        int hi=Integer.MAX_VALUE;
        int lo=Integer.MIN_VALUE;
        var target=buffer(STRIDE);
        assertEquals(1,encode(new int[]{hi,lo,hi-1,0},1,new BlockPoint(hi-1,lo+1,hi-1),ALL,target));
        assertEquals(1f,target.getFloat(0));
        assertEquals(-1f,target.getFloat(4));
        assertEquals(0f,target.getFloat(8));
        target.clear();
        int max=SurveyGpuBatchEncoder.MAX_LOCAL_OFFSET;
        assertEquals(1,encode(new int[]{max,-max,0,0},1,ZERO,ALL,target));
        assertEquals((float)max,target.getFloat(0));
        assertEquals((float)-max,target.getFloat(4));
        target.clear();
        assertTrue(SurveyGpuBatchEncoder.encode(new int[]{hi,0,0,0},1,new BlockPoint(lo,0,0),ALL,target)
                .isErrAnd(SurveyGpuBatchEncoder.Error.COORDINATE::equals));
        assertEquals(0,target.position());
    }
}
