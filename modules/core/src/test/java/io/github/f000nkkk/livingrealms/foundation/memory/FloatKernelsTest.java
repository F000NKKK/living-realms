package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.JvmCapabilities;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class FloatKernelsTest {
    @Test
    void selectionDoesNotLoadOrInventAnAccelerator() {
        var unavailable = new JvmCapabilities("test", 1, 1, false);
        var resolved = new JvmCapabilities("test", 1, 1, true);
        var scalar = FloatKernels.scalar();
        assertSame(scalar, FloatKernels.select(FloatKernels.Mode.SCALAR, unavailable, none())
                .ok().toOptional().orElseThrow());
        assertEquals(FloatKernels.Mode.SCALAR, scalar.mode());
        assertEquals(FloatKernels.Unavailable.VECTOR_MODULE_NOT_RESOLVED,
                FloatKernels.select(FloatKernels.Mode.VECTOR, unavailable, some(scalar)).err().toOptional().orElseThrow());
        assertEquals(FloatKernels.Unavailable.VECTOR_PROVIDER_MISSING,
                FloatKernels.select(FloatKernels.Mode.VECTOR, resolved, none()).err().toOptional().orElseThrow());
        assertEquals(FloatKernels.Unavailable.WRONG_PROVIDER,
                FloatKernels.select(FloatKernels.Mode.VECTOR, resolved, some(scalar)).err().toOptional().orElseThrow());
        var fixture = new FloatKernels() {
            @Override public Mode mode() { return Mode.VECTOR; }
            @Override void addRegion(java.lang.foreign.MemorySegment s, int count, float d) { fail("selection mutated storage"); }
            @Override void addScaledRegion(java.lang.foreign.MemorySegment t, java.lang.foreign.MemorySegment s, int count, float v) { fail("selection mutated storage"); }
        };
        assertSame(fixture, FloatKernels.select(FloatKernels.Mode.VECTOR, resolved, some(fixture))
                .ok().toOptional().orElseThrow());
        assertThrows(NullPointerException.class, () -> FloatKernels.select(null, resolved, none()));
        assertThrows(NullPointerException.class, () -> FloatKernels.select(FloatKernels.Mode.SCALAR, null, none()));
        assertThrows(NullPointerException.class, () -> FloatKernels.select(FloatKernels.Mode.SCALAR, resolved, null));
    }

    @Test
    void scalarPortPreservesStorageValidationAndAllocationBalance() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(128);
            var kernel = FloatKernels.scalar();
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(128).ok().toOptional().orElseThrow();
                var storage = GenerationalComponentStorage.allocate(arena, 4,
                        List.of(ArenaColumnType.FLOAT, ArenaColumnType.FLOAT, ArenaColumnType.INT))
                        .ok().toOptional().orElseThrow();
                long handle = storage.tryAcquire();
                storage.setFloat(handle, 1, 4);
                kernel.add(storage, 0, 3);
                kernel.addScaled(storage, 0, 1, 0.5f);
                assertEquals(5.0, kernel.sum(storage, 0));
                assertThrows(IllegalArgumentException.class, () -> kernel.addScaled(storage, 0, 2, 1));
                assertEquals(5.0, kernel.sum(storage, 0));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
