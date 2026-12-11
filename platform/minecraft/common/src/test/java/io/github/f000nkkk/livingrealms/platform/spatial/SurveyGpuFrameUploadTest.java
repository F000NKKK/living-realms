package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SurveyGpuFrameUploadTest {

    private static final int CAP = SurveyGpuDeviceBuffer.CAPACITY_BYTES;
    private static final int CPU = SurveyGpuStaging.FRAME_BYTES;
    private static final long TOTAL = (long) CPU + CAP;
    private static final int STRIDE = SurveyGpuBatchEncoder.STRIDE_BYTES;
    private static final BlockPoint ZERO = new BlockPoint(0,0,0);
    private static final SurveyGpuBatchEncoder.Visibility ALL = (x,y,z)->true;
    private static final int[] ONE = {1,2,3,0xff123456};

    private static final class Fixture implements SurveyGpuDeviceBuffer.Fence {
        final MemoryBudget root = new MemoryBudget(TOTAL);
        final MemoryBudget cpu = root.child(CPU);
        final MemoryBudget gpu = root.child(CAP);
        final List<String> events = new ArrayList<>();
        final Object handle = new Object();
        final SurveyGpuDeviceBuffer<Object> device = new SurveyGpuDeviceBuffer<>(gpu,
                size -> { events.add("allocate"); assertEquals(CAP,size); return handle; },
                value -> { events.add("release"); assertSame(handle,value); }, () -> {
                    events.add("insert"); return this;
                });
        ByteBuffer retained;
        boolean complete;
        boolean failUpload;
        final SurveyGpuFrameUpload<Object> upload = new SurveyGpuFrameUpload<>(cpu,device,(value,bytes)->{
            assertSame(handle,value);
            events.add("upload");
            this.retained=bytes;
            if (this.failUpload) throw new IllegalStateException("write failed");
        });

        @Override public boolean completed() {
            events.add("poll");
            return complete;
        }
        @Override public void close() {
            events.add("fence");
        }
    }

    @Test
    void fullFrameSourceRemainsUntouchedUntilFenceAndRetiresAfterDevice() {
        var f = new Fixture();
        assertTrue(f.upload.poll());
        assertEquals(SurveyGpuDeviceBuffer.State.EMPTY,f.upload.state());
        int count=SampleArchiveCodec.MAX_BLOCKS;
        int[] source=new int[count*SurveyRenderInstances.INTS_PER_INSTANCE];
        for(int i=0;i<count;i++) {
            source[i*4]=i;
            source[i*4+3]=0xffa0a0a0;
        }
        assertTrue(f.upload.submit(source,count,ZERO,ALL).isOkAnd(n->n==count));
        assertEquals(CAP,f.retained.remaining());
        assertEquals((float)(count-1),f.retained.getFloat((count-1)*STRIDE));
        var retained=f.retained;
        assertEquals(TOTAL,f.root.reservedBytes());
        assertTrue(f.upload.submit(ONE,1,ZERO,ALL).isErrAnd(error ->
                error.equals(new SurveyGpuFrameUpload.DeviceRejected(SurveyGpuDeviceBuffer.Admission.IN_FLIGHT))));
        assertSame(retained,f.retained);
        assertEquals(CAP,retained.remaining());
        assertEquals((float)(count-1),retained.getFloat((count-1)*STRIDE));
        f.complete=true;
        assertTrue(f.upload.submit(ONE,1,ZERO,ALL).isOkAnd(n->n==1));
        assertSame(retained,f.retained);
        assertEquals(STRIDE,retained.remaining());
        assertEquals(1f,retained.getFloat(0));
        assertEquals(List.of("allocate","upload","insert","poll","poll","fence","upload","insert"),f.events);
        f.complete=false;
        f.upload.retire();
        assertTrue(f.upload.submit(ONE,1,ZERO,ALL).isErrAnd(error ->
                error.equals(new SurveyGpuFrameUpload.DeviceRejected(SurveyGpuDeviceBuffer.Admission.RETIRING))));
        assertFalse(f.upload.poll());
        assertEquals(TOTAL,f.root.reservedBytes());
        assertEquals(1f,retained.getFloat(0));
        f.complete=true;
        assertTrue(f.upload.poll());
        assertTrue(f.upload.poll());
        assertEquals(0,f.root.reservedBytes());
        assertThrows(IllegalStateException.class,()->retained.get(0));
    }

    @Test
    void admissionAndPackingRefusalDoNotWrite() {
        var f=new Fixture();
        assertThrows(NullPointerException.class,()->new SurveyGpuFrameUpload<>(null,f.device,(value,bytes)->{}));
        assertThrows(NullPointerException.class,()->new SurveyGpuFrameUpload<Object>(f.cpu,null,(value,bytes)->{}));
        assertThrows(NullPointerException.class,()->new SurveyGpuFrameUpload<>(f.cpu,f.device,null));
        try(var block=f.cpu.reserve(1).ok().toOptional().orElseThrow()) {
            assertTrue(f.upload.submit(ONE,1,ZERO,ALL).isErrAnd(error ->
                    error instanceof SurveyGpuFrameUpload.StagingRejected));
        }
        assertTrue(f.events.isEmpty());
        try(var block=f.gpu.reserve(1).ok().toOptional().orElseThrow()) {
            assertTrue(f.upload.submit(ONE,1,ZERO,ALL).isErrAnd(error ->
                    error instanceof SurveyGpuFrameUpload.DeviceRejected rejected
                    && rejected.cause() instanceof SurveyGpuDeviceBuffer.MemoryRejected));
            assertEquals(0,f.cpu.reservedBytes());
        }
        assertTrue(f.events.isEmpty());
        assertTrue(f.upload.submit(ONE,2,ZERO,ALL).isErrAnd(error ->
                error.equals(new SurveyGpuFrameUpload.PackingRejected(SurveyGpuBatchEncoder.Error.SOURCE))));
        f.complete=true;
        assertTrue(f.upload.submit(ONE,1,ZERO,(x,y,z)->false).isOkAnd(n->n==0));
        assertFalse(f.events.contains("upload"));
        f.upload.retire();
        assertTrue(f.upload.poll());
        assertEquals(0,f.root.reservedBytes());
    }

    @Test
    void uncertainWriteRetainsBothResourcesAndDisablesReuse() {
        var f=new Fixture();
        f.failUpload=true;
        assertThrows(IllegalStateException.class,()->f.upload.submit(ONE,1,ZERO,ALL));
        assertEquals(SurveyGpuDeviceBuffer.State.QUARANTINED,f.upload.state());
        assertTrue(f.upload.submit(ONE,1,ZERO,ALL).isErrAnd(error ->
                error.equals(new SurveyGpuFrameUpload.DeviceRejected(SurveyGpuDeviceBuffer.Admission.QUARANTINED))));
        f.upload.retire();
        assertFalse(f.upload.poll());
        assertEquals(TOTAL,f.root.reservedBytes());
        assertEquals(List.of("allocate","upload"),f.events);
        assertEquals(1f,f.retained.getFloat(0));
    }

    @Test
    void drawSharesFenceWithSourceAndMatrixAndRejectsBusyFrame() {
        var f = new Fixture();
        var retainedMatrix = new AtomicReference<ByteBuffer>();
        var transform = new float[SurveyGpuWirePlan.MATRIX_ELEMENTS];
        transform[0] = 3;
        assertTrue(f.upload.submitDraw(ONE, 1, ZERO, ALL, transform, (handle, bytes, count, matrix) -> {
            assertSame(f.handle, handle);
            assertEquals(1, count);
            assertEquals(STRIDE, bytes.remaining());
            assertEquals(1f, bytes.getFloat(0));
            assertEquals(SurveyGpuWirePlan.MATRIX_BYTES, matrix.remaining());
            assertTrue(matrix.isReadOnly());
            assertEquals(3f, matrix.getFloat(0));
            retainedMatrix.set(matrix);
            f.retained = bytes;
            f.events.add("draw");
        }).isOkAnd(n -> n == 1));
        transform[0] = 9;
        assertTrue(f.upload.submitDraw(ONE, 1, ZERO, ALL, transform,
                (handle, bytes, count, matrix) -> fail("Busy draw")).isErrAnd(error ->
                error.equals(new SurveyGpuFrameUpload.DeviceRejected(SurveyGpuDeviceBuffer.Admission.IN_FLIGHT))));
        assertEquals(3f, retainedMatrix.get().getFloat(0));
        assertEquals(List.of("allocate", "draw", "insert", "poll"), f.events);
        f.complete = true;
        assertTrue(f.upload.submitDraw(ONE, 1, ZERO, ALL, transform, (handle, bytes, count, matrix) -> {
            assertEquals(9f, matrix.getFloat(0));
            assertEquals(1f, bytes.getFloat(0));
            f.events.add("second draw");
        }).isOk());
        assertEquals(List.of("allocate","draw","insert","poll","poll","fence","second draw","insert"), f.events);
        f.upload.retire();
        assertTrue(f.upload.poll());
        assertEquals(0, f.root.reservedBytes());
        assertThrows(IllegalStateException.class, () -> retainedMatrix.get().get(0));
    }

    @Test
    void matrixRefusalEmptyFrameAndDrawFailure() {
        var f = new Fixture();
        var matrix = new float[SurveyGpuWirePlan.MATRIX_ELEMENTS];
        assertThrows(NullPointerException.class, () -> f.upload.submitDraw(ONE,1,ZERO,ALL,matrix,null));
        assertTrue(f.upload.submitDraw(ONE,1,ZERO,ALL,new float[0],
                (handle,bytes,count,m)->fail("Invalid matrix")).isErrAnd(error ->
                error.equals(new SurveyGpuFrameUpload.MatrixRejected(SurveyGpuWirePlan.Error.MATRIX))));
        f.complete = true;
        assertTrue(f.upload.submitDraw(ONE,1,ZERO,(x,y,z)->false,matrix,
                (handle,bytes,count,m)->fail("Empty draw")).isOkAnd(n->n==0));
        assertTrue(f.upload.submitDraw(ONE,2,ZERO,ALL,matrix,
                (handle,bytes,count,m)->fail("Invalid instances")).isErrAnd(error ->
                error.equals(new SurveyGpuFrameUpload.PackingRejected(SurveyGpuBatchEncoder.Error.SOURCE))));
        assertThrows(IllegalStateException.class, () -> f.upload.submitDraw(ONE,1,ZERO,ALL,matrix,
                (handle,bytes,count,m)->{throw new IllegalStateException("Draw failed");}));
        assertEquals(SurveyGpuDeviceBuffer.State.QUARANTINED, f.upload.state());
        assertEquals(TOTAL,f.root.reservedBytes());
        assertFalse(f.upload.poll());
    }

    @Test
    void wrongThreadCannotAllocateOrAccess() throws InterruptedException {
        var f=new Fixture();
        var failure=new AtomicReference<Throwable>();
        var thread=new Thread(()->{
            try {
                assertThrows(IllegalStateException.class,()->f.upload.submit(ONE,1,ZERO,ALL));
                assertThrows(IllegalStateException.class,f.upload::poll);
                assertThrows(IllegalStateException.class,f.upload::retire);
                assertThrows(IllegalStateException.class,f.upload::state);
            } catch(Throwable problem) {
                failure.set(problem);
            }
        });
        thread.start();
        thread.join();
        assertNull(failure.get());
        assertEquals(0,f.root.reservedBytes());
    }
}
