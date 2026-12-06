package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.Size;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class MemoryScopePropertyTest {

    @Property(tries = 1000, seed = "20261225")
    void cleanupReversesRegistrationOrder(@ForAll @Size(max = 64) List<Integer> values) {
        var released = new ArrayList<Integer>();
        try (var scope = new MemoryScope(new MemoryBudget(0))) {
            for (int i = 0; i < values.size(); i++) {
                final int index = i;
                scope.own(() -> released.add(values.get(index)));
            }
        }
        var expected = new ArrayList<>(values);
        Collections.reverse(expected);
        assertEquals(expected, released);
    }
}
