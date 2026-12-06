package io.github.f000nkkk.livingrealms.foundation.memory;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.LongRange;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class HierarchicalBudgetPropertyTest {

    @Property(tries = 1000, seed = "20261228")
    void admissionUsesMinimumOfAllCeilings(
            @ForAll @LongRange(min = 0) long rootLimit,
            @ForAll @LongRange(min = 0) long worldLimit,
            @ForAll @LongRange(min = 0) long jobLimit,
            @ForAll @LongRange(min = 1) long bytes) {
        var root = new MemoryBudget(rootLimit);
        var world = root.child(worldLimit);
        var job = world.child(jobLimit);
        long limit = Math.min(rootLimit, Math.min(worldLimit, jobLimit));
        assertEquals(limit, job.availableBytes());
        var result = job.reserve(bytes);
        assertEquals(bytes <= limit, result.isOk());
        result.inspect(token -> {
            assertEquals(bytes, root.reservedBytes());
            assertEquals(bytes, world.reservedBytes());
            assertEquals(bytes, job.reservedBytes());
            token.close();
        });
        assertEquals(0, root.reservedBytes());
        assertEquals(0, world.reservedBytes());
        assertEquals(0, job.reservedBytes());
    }
}
