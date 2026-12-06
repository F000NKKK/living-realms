package io.github.f000nkkk.livingrealms.foundation.memory;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.LongRange;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class MemoryBudgetPropertyTest {

    @Property(tries = 1000, seed = "20261224")
    void admissionMatchesCapacityAndReleaseRestoresBudget(
            @ForAll @LongRange(min = 0) long capacity,
            @ForAll @LongRange(min = 1) long request) {
        var budget = new MemoryBudget(capacity);
        var result = budget.reserve(request);
        assertEquals(request <= capacity, result.isOk());
        result.inspect(token -> {
            assertEquals(request, budget.reservedBytes());
            assertEquals(capacity - request, budget.availableBytes());
            token.close();
            token.close();
        });
        assertEquals(0, budget.reservedBytes());
        assertEquals(capacity, budget.availableBytes());
    }
}
