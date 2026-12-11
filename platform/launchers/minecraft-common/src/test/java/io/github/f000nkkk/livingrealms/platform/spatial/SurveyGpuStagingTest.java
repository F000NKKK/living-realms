package io.github.f000nkkk.livingrealms.platform.spatial;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SurveyGpuStagingTest {

    private static final int BYTES = SurveyGpuBatchEncoder.MAX_BATCH_BYTES;
    private static final int STRIDE = SurveyGpuBatchEncoder.STRIDE_BYTES;
    private static final BlockPoint ZERO = new BlockPoint(0,0,0);
    private static final int[] SOURCE = {1,2,3,0xff123456, 4,5,6,0xffabcdef};
    private static final SurveyGpuBatchEncoder.Visibility ALL = (x,y,z)->true;

    private static SurveyGpuStaging create(MemoryBudget budget) {
        return SurveyGpuStaging.create(budget).ok().toOptional().orElseThrow();
    }

    @Test
    void exactChargeParentBudgetAndIdempotentPhysicalRetirement() {
        var parent = new MemoryBudget(BYTES);
        var child = parent.child(BYTES);
        assertThrows(NullPointerException.class, () -> SurveyGpuStaging.create(null));
        assertTrue(SurveyGpuStaging.create(new MemoryBudget(BYTES-1)).isErr());
        var staging = create(child);
        assertEquals(BYTES,parent.reservedBytes());
        assertEquals(BYTES,child.reservedBytes());
        assertEquals(1,parent.snapshot().activeReservations());
        assertTrue(SurveyGpuStaging.create(parent.child(BYTES)).isErr());
        staging.close();
        staging.close();
        assertEquals(0,child.reservedBytes());
        assertEquals(0,parent.reservedBytes());
        assertEquals(BYTES,parent.peakBytes());
        assertThrows(IllegalStateException.class,()->staging.packAndCopy(SOURCE,2,ZERO,ALL,bytes->{}));
        try(var replacement=create(child)) {
            assertEquals(BYTES,parent.reservedBytes());
        }
        assertEquals(0,parent.reservedBytes());
    }

    @Test
    void reusableReadOnlyViewContainsOnlyPackedPrefix() {
        var budget = new MemoryBudget(BYTES);
        var previous = new AtomicReference<ByteBuffer>();
        var calls = new AtomicInteger();
        try(var staging=create(budget)) {
            assertTrue(staging.packAndCopy(SOURCE,2,ZERO,ALL,bytes->{
                calls.incrementAndGet();
                previous.set(bytes);
                assertTrue(bytes.isDirect());
                assertTrue(bytes.isReadOnly());
                assertEquals(ByteOrder.nativeOrder(),bytes.order());
                assertEquals(0,bytes.position());
                assertEquals(2*STRIDE,bytes.remaining());
                assertEquals(1f,bytes.getFloat());
                assertEquals(2f,bytes.getFloat());
                assertEquals(3f,bytes.getFloat());
                assertEquals(0x12,Byte.toUnsignedInt(bytes.get()));
                bytes.position(bytes.limit());
            }).isOkAnd(count->count==2));
            assertTrue(staging.packAndCopy(SOURCE,2,ZERO,(x,y,z)->x==4,bytes->{
                calls.incrementAndGet();
                assertSame(previous.get(),bytes);
                assertEquals(0,bytes.position());
                assertEquals(STRIDE,bytes.remaining());
                assertEquals(4f,bytes.getFloat());
            }).isOkAnd(count->count==1));
            assertTrue(staging.packAndCopy(SOURCE,2,ZERO,(x,y,z)->false,
                    bytes->fail("Empty upload")).isOkAnd(count->count==0));
            assertTrue(staging.packAndCopy(SOURCE,3,ZERO,ALL,bytes->fail("Rejected upload")).isErr());
            assertEquals(2,calls.get());
            assertEquals(BYTES,budget.reservedBytes());
        }
        assertEquals(0,budget.reservedBytes());
        // Diagnostic access only: a physically retired foreign view is invalid.
        assertThrows(IllegalStateException.class,()->previous.get().get(0));
    }

    @Test
    void callbackFailureAndReentrantUseDoNotLeakOrPoisonStaging() {
        var budget = new MemoryBudget(BYTES);
        try(var staging=create(budget)) {
            assertThrows(NullPointerException.class,()->staging.packAndCopy(SOURCE,2,ZERO,ALL,null));
            var failure=new IllegalArgumentException("backend rejected");
            assertSame(failure,assertThrows(IllegalArgumentException.class,
                    ()->staging.packAndCopy(SOURCE,2,ZERO,ALL,bytes->{throw failure;})));
            assertTrue(staging.packAndCopy(SOURCE,2,ZERO,ALL,bytes->{
                assertThrows(IllegalStateException.class,staging::close);
                assertThrows(IllegalStateException.class,
                        ()->staging.packAndCopy(SOURCE,2,ZERO,ALL,other->{}));
                assertEquals(BYTES,budget.reservedBytes());
            }).isOk());
            assertTrue(staging.packAndCopy(SOURCE,1,ZERO,ALL,bytes->{}).isOkAnd(count->count==1));
        }
        assertEquals(0,budget.reservedBytes());
    }

    @Test
    void injectedAllocationCanPublishAndReleaseNormally() {
        var budget = new MemoryBudget(BYTES);
        var segment = new AtomicReference<MemorySegment>();
        try (var staging = SurveyGpuStaging.create(budget, Arena::ofConfined, arena -> {
            var memory = arena.allocate(BYTES, Float.BYTES);
            segment.set(memory);
            return memory.asByteBuffer().order(ByteOrder.nativeOrder());
        }).ok().toOptional().orElseThrow()) {
            assertEquals(BYTES, budget.reservedBytes());
            assertTrue(staging.packAndCopy(SOURCE, 2, ZERO, ALL,
                    bytes -> assertEquals(2 * STRIDE, bytes.remaining())).isOk());
            assertTrue(segment.get().scope().isAlive());
        }
        assertFalse(segment.get().scope().isAlive());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void nativeAllocationFailuresReleaseChargeOnlyAfterConfirmedCleanup() {
        var budget = new MemoryBudget(BYTES);
        var opening = new IllegalStateException("arena open failed");
        assertSame(opening, assertThrows(IllegalStateException.class, () ->
                SurveyGpuStaging.create(budget, () -> { throw opening; },
                        arena -> fail("No arena transferred"))));
        assertEquals(0, budget.reservedBytes());
        assertThrows(NullPointerException.class, () ->
                SurveyGpuStaging.create(budget, () -> null, arena -> fail("No arena transferred")));
        assertEquals(0, budget.reservedBytes());

        var segment = new AtomicReference<MemorySegment>();
        var allocation = new IllegalArgumentException("native allocation failed");
        assertSame(allocation, assertThrows(IllegalArgumentException.class, () ->
                SurveyGpuStaging.create(budget, Arena::ofConfined, arena -> {
                    segment.set(arena.allocate(1));
                    throw allocation;
                })));
        assertFalse(segment.get().scope().isAlive());
        assertEquals(0, budget.reservedBytes());
        assertThrows(NullPointerException.class, () ->
                SurveyGpuStaging.create(budget, Arena::ofConfined, arena -> null));
        assertEquals(0, budget.reservedBytes());

        assertThrows(NullPointerException.class, () ->
                SurveyGpuStaging.create(budget, null, arena -> fail("Invalid factory")));
        assertThrows(NullPointerException.class, () ->
                SurveyGpuStaging.create(budget, Arena::ofConfined, null));
        assertEquals(0, budget.reservedBytes());
        // Fault injection violates the allocation contract: the owner cannot
        // confirm its own release. Keep the reservation rather than double-spend it.
        var uncertain = new IllegalStateException("foreign allocator closed arena");
        assertSame(uncertain, assertThrows(IllegalStateException.class, () ->
                SurveyGpuStaging.create(budget, Arena::ofConfined, arena -> {
                    arena.close();
                    throw uncertain;
                })));
        assertEquals(1, uncertain.getSuppressed().length);
        assertEquals(BYTES, budget.reservedBytes());
        assertTrue(SurveyGpuStaging.create(budget).isErr());
    }

    @Test
    void wrongThreadCannotReadOrReleaseOwnerMemory() throws InterruptedException {
        var budget = new MemoryBudget(BYTES);
        try(var staging=create(budget)) {
            var failures=new AtomicReference<Throwable>();
            var thread=new Thread(()->{
                try {
                    assertThrows(IllegalStateException.class,staging::close);
                    assertThrows(IllegalStateException.class,
                            ()->staging.packAndCopy(SOURCE,2,ZERO,ALL,bytes->{}));
                } catch(Throwable failure) {
                    failures.set(failure);
                }
            });
            thread.start();
            thread.join();
            assertNull(failures.get());
            assertEquals(BYTES,budget.reservedBytes());
            assertTrue(staging.packAndCopy(SOURCE,2,ZERO,ALL,bytes->{}).isOk());
        }
        assertEquals(0,budget.reservedBytes());
    }
}
