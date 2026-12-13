package io.github.f000nkkk.livingrealms.foundation.memory;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ProcessMemoryBudgetTest {
    private static final long GIB = 1024L * 1024 * 1024;

    @Test
    void profilesFollowTheJvmHeapAndLeaveHeadroom() {
        assertThrows(IllegalArgumentException.class, () -> ProcessMemoryBudget.allowance(-1));
        assertEquals(0, ProcessMemoryBudget.allowance(0));
        assertEquals(GIB / 8, ProcessMemoryBudget.allowance(GIB / 2));
        assertEquals(GIB / 2, ProcessMemoryBudget.allowance(2 * GIB));
        assertEquals(GIB - 1, ProcessMemoryBudget.allowance(4 * GIB - 1));
        assertEquals(GIB, ProcessMemoryBudget.allowance(4 * GIB));
        assertEquals(2 * GIB, ProcessMemoryBudget.allowance(6 * GIB));
        assertEquals(3 * GIB, ProcessMemoryBudget.allowance(8 * GIB));
        assertEquals(3 * GIB, ProcessMemoryBudget.allowance(Long.MAX_VALUE));
    }

    @Test
    void siblingBudgetsCompeteAndReleaseWithoutAllocatingPayload() {
        long capacity = ProcessMemoryBudget.allowance(6 * GIB);
        var root = new MemoryBudget(capacity);
        var world = root.child(capacity);
        var simulation = root.child(64 * 1024L * 1024);
        assertEquals(0, root.reservedBytes());
        assertEquals(0, root.peakBytes());
        try (var occupied = world.reserve(capacity - 16).ok().toOptional().orElseThrow()) {
            assertEquals(16, simulation.availableBytes());
            assertTrue(simulation.reserve(17).isErr());
            assertEquals(capacity - 16, root.reservedBytes());
            try (var rest = simulation.reserve(16).ok().toOptional().orElseThrow()) {
                assertEquals(capacity, root.reservedBytes());
                assertTrue(world.reserve(1).isErr());
            }
        }
        assertEquals(0, root.reservedBytes());
        assertEquals(capacity, root.peakBytes());
    }

    @Test
    void publishedChildrenUseTheSameProcessRootAndRetainLocalCaps() {
        var world = ProcessMemoryBudget.child(16);
        var simulation = ProcessMemoryBudget.child(32);
        var before = ProcessMemoryBudget.snapshot();
        assertEquals(ProcessMemoryBudget.allowance(Runtime.getRuntime().maxMemory()), before.capacityBytes());
        assertEquals(16, world.capacityBytes());
        assertEquals(32, simulation.capacityBytes());
        assertTrue(world.reserve(17).isErr());
        try (var levelLease = world.reserve(16).ok().toOptional().orElseThrow();
                var simulationLease = simulation.reserve(24).ok().toOptional().orElseThrow()) {
            assertEquals(before.reservedBytes() + 40, ProcessMemoryBudget.snapshot().reservedBytes());
        }
        assertEquals(before.reservedBytes(), ProcessMemoryBudget.snapshot().reservedBytes());
    }
}
