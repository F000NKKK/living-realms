package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SurveyGpuDeviceBufferTest {

    private static final int BYTES = SurveyGpuDeviceBuffer.CAPACITY_BYTES;

    private static final class Fixture implements SurveyGpuDeviceBuffer.Fence {
        final MemoryBudget budget = new MemoryBudget(BYTES);
        final ArrayList<String> events = new ArrayList<>();
        final Object handle = new Object();
        final SurveyGpuDeviceBuffer<Object> owner = new SurveyGpuDeviceBuffer<>(budget,
                this::allocate, this::release, this::insert);
        String failAt = "";
        boolean ready;

        Object allocate(int bytes) {
            assertEquals(BYTES, bytes);
            step("allocate");
            return handle;
        }

        void release(Object actual) {
            assertSame(handle, actual);
            step("release");
        }

        SurveyGpuDeviceBuffer.Fence insert() {
            step("insert");
            return this;
        }

        @Override public boolean completed() {
            step("poll");
            return ready;
        }

        @Override public void close() {
            step("fence");
        }

        private void step(String event) {
            assertEquals(BYTES, budget.reservedBytes());
            events.add(event);
            if (event.equals(failAt)) {
                throw new IllegalStateException(event);
            }
        }
    }

    @Test
    void boundedGenerationAndNonblockingRetirement() {
        assertEquals(65536, BYTES);
        var f = new Fixture();
        assertEquals(SurveyGpuDeviceBuffer.State.EMPTY, f.owner.state());
        assertTrue(f.owner.poll());
        f.owner.retire();
        assertTrue(f.events.isEmpty());
        try (var competing = f.budget.reserve(1).ok().toOptional().orElseThrow()) {
            assertTrue(f.owner.prepare().isErrAnd(error ->
                    error instanceof SurveyGpuDeviceBuffer.MemoryRejected));
            assertTrue(f.events.isEmpty());
        }
        assertSame(f.handle, f.owner.prepare().ok().toOptional().orElseThrow());
        assertSame(f.handle, f.owner.prepare().ok().toOptional().orElseThrow());
        assertEquals(SurveyGpuDeviceBuffer.State.READY, f.owner.state());
        assertFalse(f.owner.poll());
        f.owner.retire();
        f.owner.retire();
        assertEquals(SurveyGpuDeviceBuffer.State.RETIRING, f.owner.state());
        assertTrue(f.owner.prepare().isErrAnd(SurveyGpuDeviceBuffer.Admission.RETIRING::equals));
        assertFalse(f.owner.poll());
        assertEquals(BYTES, f.budget.reservedBytes());
        assertEquals(List.of("allocate","insert","poll"), f.events);
        f.ready = true;
        assertTrue(f.owner.poll());
        assertTrue(f.owner.poll());
        assertEquals(List.of("allocate","insert","poll","poll","fence","release"), f.events);
        assertEquals(0, f.budget.reservedBytes());
        assertEquals(SurveyGpuDeviceBuffer.State.EMPTY, f.owner.state());
        assertSame(f.handle, f.owner.prepare().ok().toOptional().orElseThrow());
        f.owner.retire();
        assertTrue(f.owner.poll());
        assertEquals(0, f.budget.reservedBytes());
        assertEquals(BYTES, f.budget.peakBytes());
    }

    @Test
    void uncertainForeignOperationsQuarantineWithoutRetryOrReplacement() {
        for (String phase : List.of("allocate","insert","poll","fence","release")) {
            var f = new Fixture();
            f.failAt = phase;
            f.ready = true;
            assertEquals(phase, assertThrows(IllegalStateException.class, () -> {
                f.owner.prepare();
                f.owner.retire();
                f.owner.poll();
            }).getMessage());
            var events = List.copyOf(f.events);
            assertEquals(SurveyGpuDeviceBuffer.State.QUARANTINED, f.owner.state());
            assertEquals(BYTES, f.budget.reservedBytes());
            assertTrue(f.owner.prepare().isErrAnd(SurveyGpuDeviceBuffer.Admission.QUARANTINED::equals));
            f.owner.retire();
            assertFalse(f.owner.poll());
            assertEquals(events, f.events);
            assertTrue(f.budget.reserve(1).isErr());
        }
    }

    @Test
    void nullContractsAndUnknownHandleOrFenceRemainConservative() {
        var f = new Fixture();
        assertThrows(NullPointerException.class, () -> new SurveyGpuDeviceBuffer<>(
                null, f::allocate, f::release, f::insert));
        assertThrows(NullPointerException.class, () -> new SurveyGpuDeviceBuffer<>(
                f.budget, null, f::release, f::insert));
        assertThrows(NullPointerException.class, () -> new SurveyGpuDeviceBuffer<>(
                f.budget, f::allocate, null, f::insert));
        assertThrows(NullPointerException.class, () -> new SurveyGpuDeviceBuffer<>(
                f.budget, f::allocate, f::release, null));
        var absent = new SurveyGpuDeviceBuffer<Object>(f.budget, bytes -> null, f::release, f::insert);
        assertThrows(NullPointerException.class, absent::prepare);
        assertEquals(SurveyGpuDeviceBuffer.State.QUARANTINED, absent.state());
        assertEquals(BYTES, f.budget.reservedBytes());
        var other = new Fixture();
        var missingFence = new SurveyGpuDeviceBuffer<>(other.budget,
                other::allocate, other::release, () -> null);
        assertTrue(missingFence.prepare().isOk());
        assertThrows(NullPointerException.class, missingFence::retire);
        assertEquals(SurveyGpuDeviceBuffer.State.QUARANTINED, missingFence.state());
        assertEquals(BYTES, other.budget.reservedBytes());
    }

    @Test
    void submissionWaitsWithoutBlockingAndReusesCompletedAllocation() {
        var f = new Fixture();
        assertTrue(f.owner.submit(actual -> {
            assertSame(f.handle, actual);
            f.step("commands");
        }).isOk());
        assertEquals(SurveyGpuDeviceBuffer.State.IN_FLIGHT, f.owner.state());
        assertFalse(f.owner.poll());
        assertTrue(f.owner.submit(actual -> fail("In-flight write"))
                .isErrAnd(SurveyGpuDeviceBuffer.Admission.IN_FLIGHT::equals));
        assertEquals(List.of("allocate","commands","insert","poll"), f.events);
        assertEquals(BYTES, f.budget.reservedBytes());
        f.ready = true;
        assertTrue(f.owner.submit(actual -> {
            assertSame(f.handle, actual);
            f.step("second commands");
        }).isOk());
        assertEquals(List.of("allocate","commands","insert","poll","poll","fence","second commands","insert"),
                f.events);
        assertEquals(SurveyGpuDeviceBuffer.State.IN_FLIGHT, f.owner.state());
        f.ready = false;
        f.owner.retire();
        f.owner.retire();
        assertTrue(f.owner.submit(actual -> fail("Retiring write"))
                .isErrAnd(SurveyGpuDeviceBuffer.Admission.RETIRING::equals));
        assertFalse(f.owner.poll());
        assertEquals(BYTES, f.budget.reservedBytes());
        f.ready = true;
        assertTrue(f.owner.poll());
        assertEquals(List.of("allocate","commands","insert","poll","poll","fence","second commands","insert",
                "poll","poll","fence","release"), f.events);
        assertEquals(0, f.budget.reservedBytes());
        assertEquals(BYTES, f.budget.peakBytes());
    }

    @Test
    void submissionFailureOrFenceUncertaintyPreventsReuse() {
        for (String phase : List.of("commands","insert","poll","fence")) {
            var f = new Fixture();
            f.ready = true;
            if (phase.equals("poll") || phase.equals("fence")) {
                assertTrue(f.owner.submit(actual -> f.step("initial")).isOk());
            }
            f.failAt = phase;
            assertEquals(phase, assertThrows(IllegalStateException.class, () ->
                    f.owner.submit(actual -> f.step("commands"))).getMessage());
            var events = List.copyOf(f.events);
            assertEquals(SurveyGpuDeviceBuffer.State.QUARANTINED, f.owner.state());
            assertEquals(BYTES, f.budget.reservedBytes());
            assertTrue(f.owner.submit(actual -> fail("Uncertain write"))
                    .isErrAnd(SurveyGpuDeviceBuffer.Admission.QUARANTINED::equals));
            f.owner.retire();
            assertFalse(f.owner.poll());
            assertEquals(events, f.events);
        }
    }

    @Test
    void submissionAdmissionAndReentryCannotIssueCommands() {
        var f = new Fixture();
        assertThrows(NullPointerException.class, () -> f.owner.submit(null));
        assertTrue(f.events.isEmpty());
        try (var competing = f.budget.reserve(1).ok().toOptional().orElseThrow()) {
            assertTrue(f.owner.submit(actual -> fail("Unfunded write"))
                    .isErrAnd(error -> error instanceof SurveyGpuDeviceBuffer.MemoryRejected));
        }
        assertTrue(f.owner.submit(actual -> {
            assertTrue(f.owner.submit(nested -> fail("Reentrant write"))
                    .isErrAnd(SurveyGpuDeviceBuffer.Admission.QUARANTINED::equals));
            f.step("outer");
        }).isOk());
        f.ready = true;
        f.owner.retire();
        assertTrue(f.owner.poll());
        assertEquals(List.of("allocate","outer","insert","poll","fence","release"), f.events);
    }

    @Test
    void wrongThreadCannotPublishPollOrRetire() throws InterruptedException {
        var f = new Fixture();
        assertTrue(f.owner.prepare().isOk());
        var failure = new AtomicReference<Throwable>();
        var thread = new Thread(() -> {
            try {
                assertThrows(IllegalStateException.class, f.owner::state);
                assertThrows(IllegalStateException.class, f.owner::prepare);
                assertThrows(IllegalStateException.class, f.owner::retire);
                assertThrows(IllegalStateException.class, f.owner::poll);
                assertThrows(IllegalStateException.class, () -> f.owner.submit(actual -> fail("Wrong thread")));
            } catch (Throwable problem) {
                failure.set(problem);
            }
        });
        thread.start();
        thread.join();
        assertNull(failure.get());
        assertEquals(List.of("allocate"), f.events);
        f.ready = true;
        f.owner.retire();
        assertTrue(f.owner.poll());
        assertEquals(0, f.budget.reservedBytes());
    }
}
