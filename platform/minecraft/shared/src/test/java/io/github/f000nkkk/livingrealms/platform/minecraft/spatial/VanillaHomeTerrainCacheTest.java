package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch.Edge;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class VanillaHomeTerrainCacheTest {
    @Test
    void cachesBothDirectionsSeparatelyIncludingUnavailableEdges() {
        var left = new BlockPoint(-23, 181, 91);
        var right = new BlockPoint(-22, 181, 91);
        var reads = new AtomicInteger();
        var cache = new VanillaHomeTerrainCache(left, (from, to) -> {
            reads.incrementAndGet();
            return from.equals(left) ? Edge.UNAVAILABLE : Edge.BLOCKED;
        }, 2);
        for (int attempt = 0; attempt < 4; attempt++) {
            assertEquals(Edge.UNAVAILABLE, cache.read(left, right));
            assertEquals(Edge.BLOCKED, cache.read(right, left));
        }
        assertEquals(2, reads.get());
        assertEquals(Edge.UNAVAILABLE, cache.read(left, new BlockPoint(-23, 181, 92)));
        assertEquals(2, reads.get());
    }

    @Test
    void refusesOverflowNonLevelAndUnreachableGeometryBeforeConsultingTerrain() {
        var edgeOfWorld = new BlockPoint(Integer.MIN_VALUE, 100, -12);
        var cache = new VanillaHomeTerrainCache(edgeOfWorld, (from, to) -> fail("invalid geometry must not read the world"));
        assertEquals(Edge.BLOCKED, cache.read(edgeOfWorld, new BlockPoint(Integer.MAX_VALUE, 100, -12)));
        assertEquals(Edge.BLOCKED, cache.read(edgeOfWorld, new BlockPoint(Integer.MIN_VALUE + 1, 101, -12)));
        assertEquals(Edge.BLOCKED, cache.read(edgeOfWorld, new BlockPoint(Integer.MIN_VALUE + 1, 100, -11)));
        assertEquals(Edge.UNAVAILABLE, cache.read(new BlockPoint(Integer.MIN_VALUE + 16, 100, -12),
                new BlockPoint(Integer.MIN_VALUE + 17, 100, -12)));
    }
}
