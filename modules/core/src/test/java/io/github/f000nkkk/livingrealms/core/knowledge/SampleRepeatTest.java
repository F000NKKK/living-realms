package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneDefinition;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SampleRepeatTest {

    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId ROAD = new NamespacedId("livingrealms", "roadway");
    private static final NamespacedId STONE = new NamespacedId("test", "stone");
    private static final int ORIGIN = -10;

    private static BlockSample capture(int width, int height, int depth, BlockSample.Reader reader,
            MemoryBudget memory) {
        var zone = new SpatialZone(new UUID(0, 1), new UUID(0, 2),
                new ZoneDefinition(WORLD, ROAD, new Cuboid(new BlockPoint(ORIGIN, ORIGIN, ORIGIN),
                        new BlockPoint(ORIGIN + width - 1, ORIGIN + height - 1, ORIGIN + depth - 1))),
                new Revision(2), new Revision(1), new Revision(2));
        return BlockSample.capture(zone, reader, width * height * depth, 32, memory)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static SampleBlockState state(String value) {
        return new SampleBlockState(STONE, Map.of("variant", value));
    }

    private static void assertPattern(String pattern, SampleRepeat.Axis axis, int expected) {
        int width = axis == SampleRepeat.Axis.X ? pattern.length() : 1;
        int depth = axis == SampleRepeat.Axis.Z ? pattern.length() : 1;
        var memory = new MemoryBudget((long) pattern.length() * Integer.BYTES);
        var scratch = new MemoryBudget((long) pattern.length() * Integer.BYTES);
        try (var sample = capture(width, 1, depth,
                (x, y, z) -> some(state(pattern.substring(
                        (axis == SampleRepeat.Axis.X ? x : z) - ORIGIN,
                        (axis == SampleRepeat.Axis.X ? x : z) - ORIGIN + 1))), memory)) {
            var result = SampleRepeat.period(sample, axis, scratch);
            if (expected == 0) {
                assertTrue(result.isErrAnd(SampleRepeat.Error.NO_COMPLETE_REPEAT::equals));
            } else {
                assertEquals(expected, result.unwrapOrElse(error -> { throw new AssertionError(error); }));
            }
            assertEquals(0, scratch.reservedBytes());
            assertEquals(0, scratch.snapshot().activeReservations());
            assertEquals((long) pattern.length() * Integer.BYTES, memory.reservedBytes());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void findsShortestCompleteRepeatOnBothAxesAndRejectsPartialPatterns() {
        for (var axis : SampleRepeat.Axis.values()) {
            assertPattern("a", axis, 0);
            assertPattern("aa", axis, 1);
            assertPattern("abab", axis, 2);
            assertPattern("abcabcabc", axis, 3);
            assertPattern("aabaaab", axis, 0);
            assertPattern("aabaab", axis, 3);
            assertPattern("abababa", axis, 0);
            assertPattern("abc", axis, 0);
        }
    }

    @Test
    void comparesFullCrossSectionIncludingHeightAndBlockProperties() {
        var memory = new MemoryBudget(4L * 3 * 2 * Integer.BYTES);
        var scratch = new MemoryBudget(4L * Integer.BYTES);
        for (var axis : SampleRepeat.Axis.values()) {
            int width = axis == SampleRepeat.Axis.X ? 4 : 3;
            int depth = axis == SampleRepeat.Axis.Z ? 4 : 3;
            try (var sample = capture(width, 2, depth, (x, y, z) -> {
                int longitudinal = (axis == SampleRepeat.Axis.X ? x : z) - ORIGIN;
                int transverse = (axis == SampleRepeat.Axis.X ? z : x) - ORIGIN;
                return some(state((longitudinal % 2) + ":" + transverse + ":" + y));
            }, memory)) {
                assertEquals(2, SampleRepeat.period(sample, axis, scratch)
                        .unwrapOrElse(error -> { throw new AssertionError(error); }));
            }
            try (var sample = capture(width, 2, depth, (x, y, z) -> {
                int longitudinal = (axis == SampleRepeat.Axis.X ? x : z) - ORIGIN;
                int transverse = (axis == SampleRepeat.Axis.X ? z : x) - ORIGIN;
                return some(state(longitudinal == 3 && transverse == 2 && y == ORIGIN + 1
                        ? "different" : (longitudinal % 2) + ":" + transverse + ":" + y));
            }, memory)) {
                assertTrue(SampleRepeat.period(sample, axis, scratch)
                        .isErrAnd(SampleRepeat.Error.NO_COMPLETE_REPEAT::equals));
            }
        }
        assertEquals(0, memory.reservedBytes());
        assertEquals(0, scratch.reservedBytes());
    }

    @Test
    void rejectsScratchRefusalAndInvalidTrustedLifecycle() {
        var memory = new MemoryBudget(16);
        var scratch = new MemoryBudget(15);
        var sample = capture(4, 1, 1, (x, y, z) -> some(state("a")), memory);
        try (sample) {
            assertTrue(SampleRepeat.period(sample, SampleRepeat.Axis.X, scratch)
                    .isErrAnd(SampleRepeat.Error.MEMORY_CAPACITY::equals));
            assertEquals(0, scratch.snapshot().peakBytes());
            assertEquals(16, memory.reservedBytes());
            assertThrows(NullPointerException.class, () -> SampleRepeat.period(null, SampleRepeat.Axis.X, scratch));
            assertThrows(NullPointerException.class, () -> SampleRepeat.period(sample, null, scratch));
            assertThrows(NullPointerException.class, () -> SampleRepeat.period(sample, SampleRepeat.Axis.X, null));
        }
        assertThrows(IllegalStateException.class, () -> SampleRepeat.period(sample, SampleRepeat.Axis.X, scratch));
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void agreesWithIndependentExhaustiveDivisorOracle() {
        for (int length = 2; length <= 7; length++) {
            for (int mask = 0; mask < (1 << length); mask++) {
                var value = new StringBuilder(length);
                for (int index = 0; index < length; index++) {
                    value.append((mask & (1 << index)) == 0 ? 'a' : 'b');
                }
                String pattern = value.toString();
                int expected = 0;
                for (int period = 1; period <= length / 2; period++) {
                    if (length % period != 0) {
                        continue;
                    }
                    if (pattern.substring(0, period).repeat(length / period).equals(pattern)) {
                        expected = period;
                        break;
                    }
                }
                assertPattern(pattern, SampleRepeat.Axis.X, expected);
                assertPattern(pattern, SampleRepeat.Axis.Z, expected);
            }
        }
    }
}
