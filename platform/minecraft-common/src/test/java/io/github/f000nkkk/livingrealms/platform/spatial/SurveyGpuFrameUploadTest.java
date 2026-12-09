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
    private static final int STRIDE = SurveyGpuBatchEncoder.STRIDE_BYTES;
    private static final BlockPoint ZERO = new BlockPoint(0,0,0);
    private static final SurveyGpuBatchEncoder.Visibility ALL = (x,y,z)->true;
    private static final int[] ONE = {1,2,3,0xff123456};

    private static final class Fixture implements SurveyGpuDeviceBuffer.Fence {
        final MemoryBudget root = new MemoryBudget(2L * CAP);
        final MemoryBudget cpu = root.child(CAP);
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
        assertEquals(2L*CAP,f.root.reservedBytes());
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
        assertEquals(2L*CAP,f.root.reservedBytes());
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
        assertEquals(2L*CAP,f.root.reservedBytes());
        assertEquals(List.of("allocate","upload"),f.events);
        assertEquals(1f,f.retained.getFloat(0));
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
