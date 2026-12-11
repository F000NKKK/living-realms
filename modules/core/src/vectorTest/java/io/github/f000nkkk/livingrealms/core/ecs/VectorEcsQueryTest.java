package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.JvmCapabilities;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.FloatKernels;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.VectorFloatKernels;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class VectorEcsQueryTest {
    @Test
    void explicitVectorQueryMatchesScalarAcrossChunkBoundaries() {
        var id = new NamespacedId("livingrealms", "motion");
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(id, 1, List.of(
                new ComponentField(new NamespacedId("livingrealms", "position"), ArenaColumnType.FLOAT),
                new ComponentField(new NamespacedId("livingrealms", "velocity"), ArenaColumnType.FLOAT),
                new ComponentField(new NamespacedId("livingrealms", "marker"), ArenaColumnType.INT))));
        var catalog = builder.build(Revision.INITIAL);
        var empty = ArchetypeSignature.of(catalog, List.of());
        var motion = ArchetypeSignature.of(catalog, List.of(id));
        var layout = new ArchetypeLayout(motion);
        var spec = new QuerySpecification(motion, empty, empty);
        var selected = FloatKernels.select(FloatKernels.Mode.VECTOR, JvmCapabilities.capture(),
                some(VectorFloatKernels.provider())).unwrapOrElse(error -> { throw new AssertionError(error); });
        int lanes = VectorFloatKernels.lanes();
        int count = lanes * 2 + 3;
        for (var backend : MemoryBackend.values()) {
            int bytes = Math.max(65536, count * 512);
            var budget = new MemoryBudget(2L * bytes);
            try (var a = EcsStorage.open(budget, backend, bytes, count + 2, catalog).unwrapOrElse(error -> {
                    throw new AssertionError(error);
                }); var b = EcsStorage.open(budget, backend, bytes, count + 2, catalog).unwrapOrElse(error -> {
                    throw new AssertionError(error);
                })) {
                var scalar = a.prepareQuery(spec);
                var vector = b.prepareQuery(spec, selected);
                long[] aa = new long[count];
                long[] bb = new long[count];
                for (int i = 0; i < count; i++) {
                    aa[i] = a.tryCreateLocal(layout, lanes + 1).unwrapOrElse(error -> { throw new AssertionError(error); });
                    bb[i] = b.tryCreateLocal(layout, lanes + 1).unwrapOrElse(error -> { throw new AssertionError(error); });
                    float value = switch (i % 5) {
                        case 0 -> -0.0f;
                        case 1 -> Float.NaN;
                        case 2 -> Float.POSITIVE_INFINITY;
                        default -> i * 0.125f;
                    };
                    a.setFloat(aa[i], 0, 0, value);
                    b.setFloat(bb[i], 0, 0, value);
                    a.setFloat(aa[i], 0, 1, i - 2f);
                    b.setFloat(bb[i], 0, 1, i - 2f);
                }
                assertTrue(a.destroyLocal(aa[0]));
                assertTrue(b.destroyLocal(bb[0]));
                for (float scale : new float[]{0.5f, -0.25f, 0f, Float.NaN}) {
                    for (var query : List.of(scalar, vector)) {
                        query.forEachChunk(chunk -> {
                            chunk.addFloats(0, 0, 2);
                            chunk.addScaledFloats(0, 0, 0, 1, scale);
                            chunk.addScaledFloats(0, 1, 0, 1, scale);
                            double before = chunk.sumFloats(0, 0);
                            assertThrows(IllegalArgumentException.class, () -> chunk.addScaledFloats(0, 0, 0, 2, 1));
                            assertEquals(Double.doubleToLongBits(before), Double.doubleToLongBits(chunk.sumFloats(0, 0)));
                        });
                    }
                    for (int i = 1; i < count; i++) {
                        for (int f = 0; f < 2; f++) {
                            assertEquals(Float.floatToIntBits(a.getFloat(aa[i], 0, f)),
                                    Float.floatToIntBits(b.getFloat(bb[i], 0, f)));
                        }
                    }
                }
                long fresh = b.tryCreateLocal(layout, lanes + 1).unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(0f, b.getFloat(fresh, 0, 0));
                assertEquals(count, vector.count());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
