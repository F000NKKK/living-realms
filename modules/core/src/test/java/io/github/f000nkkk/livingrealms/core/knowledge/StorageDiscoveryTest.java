package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.StorageDiscovery.Observation.*;
import static org.junit.jupiter.api.Assertions.*;

final class StorageDiscoveryTest {

    private static final Cuboid BOUNDS = new Cuboid(new BlockPoint(-2, 4, -3), new BlockPoint(-1, 5, -2));

    @Test
    void exactOrderAndPartialLastPageWithoutDuplicates() {
        var seen = new ArrayList<BlockPoint>();
        StorageDiscovery.Reader reader = point -> {
            seen.add(point);
            return point.x() == -1 ? CANDIDATE : OTHER;
        };
        var first = StorageDiscovery.scan(BOUNDS, 0, 3, reader).ok().toOptional().orElseThrow();
        var second = StorageDiscovery.scan(BOUNDS, first.next(), 3, reader).ok().toOptional().orElseThrow();
        var third = StorageDiscovery.scan(BOUNDS, second.next(), 3, reader).ok().toOptional().orElseThrow();
        assertEquals(List.of(new BlockPoint(-2, 4, -3), new BlockPoint(-1, 4, -3),
                new BlockPoint(-2, 4, -2), new BlockPoint(-1, 4, -2),
                new BlockPoint(-2, 5, -3), new BlockPoint(-1, 5, -3),
                new BlockPoint(-2, 5, -2), new BlockPoint(-1, 5, -2)), seen);
        assertEquals(new StorageDiscovery.Page(0, 3, 8, List.of(seen.get(1))), first);
        assertEquals(new StorageDiscovery.Page(3, 6, 8, List.of(seen.get(3), seen.get(5))), second);
        assertEquals(new StorageDiscovery.Page(6, 8, 8, List.of(seen.get(7))), third);
        assertThrows(UnsupportedOperationException.class, () -> first.candidates().clear());
        assertEquals(List.of(), StorageDiscovery.scan(BOUNDS, 0, 1, ignored -> OTHER)
                .ok().toOptional().orElseThrow().candidates());
    }

    @Test
    void refusesUnavailableWithoutPublishingPartialPage() {
        var seen = new ArrayList<BlockPoint>();
        var missing = new BlockPoint(-1, 4, -3);
        var result = StorageDiscovery.scan(BOUNDS, 0, 8, point -> {
            seen.add(point);
            return point.equals(missing) ? UNAVAILABLE : CANDIDATE;
        });
        assertEquals(new StorageDiscovery.Unavailable(missing), result.err().toOptional().orElseThrow());
        assertEquals(List.of(BOUNDS.min(), missing), seen);
        assertEquals(8, StorageDiscovery.scan(BOUNDS, 0, 8, ignored -> CANDIDATE)
                .ok().toOptional().orElseThrow().candidates().size());
        assertThrows(NullPointerException.class, () -> StorageDiscovery.scan(BOUNDS, 0, 1, ignored -> null));
    }

    @Test
    void validatesLimitsBeforeReadingAndHandlesExtremeCoordinates() {
        StorageDiscovery.Reader forbidden = point -> fail("invalid scan reached world");
        for (int start : new int[]{-1, 8, Integer.MAX_VALUE}) {
            assertTrue(StorageDiscovery.scan(BOUNDS, start, 1, forbidden)
                    .isErrAnd(StorageDiscovery.Admission.RANGE::equals));
        }
        for (int quota : new int[]{-1, 0, StorageDiscovery.MAX_READS + 1}) {
            assertTrue(StorageDiscovery.scan(BOUNDS, 0, quota, forbidden)
                    .isErrAnd(StorageDiscovery.Admission.RANGE::equals));
        }
        var huge = new Cuboid(new BlockPoint(Integer.MIN_VALUE, 0, 0),
                new BlockPoint(Integer.MAX_VALUE, 0, 0));
        assertTrue(StorageDiscovery.scan(huge, 0, 1, forbidden)
                .isErrAnd(StorageDiscovery.Admission.VOLUME::equals));
        var exact = new Cuboid(new BlockPoint(Integer.MAX_VALUE - StorageDiscovery.MAX_VOLUME + 1,
                Integer.MIN_VALUE, Integer.MAX_VALUE), new BlockPoint(Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE));
        var page = StorageDiscovery.scan(exact, StorageDiscovery.MAX_VOLUME - StorageDiscovery.MAX_READS,
                StorageDiscovery.MAX_READS, ignored -> CANDIDATE).ok().toOptional().orElseThrow();
        assertEquals(StorageDiscovery.MAX_VOLUME, page.next());
        assertEquals(StorageDiscovery.MAX_READS, page.candidates().size());
        assertEquals(exact.max(), page.candidates().getLast());
        assertThrows(NullPointerException.class, () -> StorageDiscovery.scan(null, 0, 1, forbidden));
        assertThrows(NullPointerException.class, () -> StorageDiscovery.scan(BOUNDS, 0, 1, null));
    }
}
