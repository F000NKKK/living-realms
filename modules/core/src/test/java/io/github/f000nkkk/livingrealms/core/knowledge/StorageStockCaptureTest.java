package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneDefinition;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class StorageStockCaptureTest {

    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId OTHER = new NamespacedId("minecraft", "the_nether");
    private static final NamespacedId STONE = new NamespacedId("minecraft", "stone");
    private static final BlockPoint A = new BlockPoint(0, 64, 0);
    private static final BlockPoint B = new BlockPoint(1, 64, 0);
    private static final SpatialZone ZONE = new SpatialZone(new UUID(0, 1), new UUID(0, 2),
            new ZoneDefinition(WORLD, new NamespacedId("test", "storage"),
                    new Cuboid(A, new BlockPoint(StorageStockGroup.MAX_SOURCES, 64, 0))),
            new Revision(2), new Revision(1), new Revision(2));

    private static StorageDiscoverySession.Completed discovery(List<BlockPoint> points) {
        return new StorageDiscoverySession.Completed(ZONE, points);
    }

    private static StorageStockGroup.Source source(NamespacedId dimension, BlockPoint point) {
        var budget = new MemoryBudget(Integer.BYTES);
        var snapshot = StorageStockSnapshot.capture(List.of(new StorageStockSnapshot.Slot(
                STONE, 3, StorageStockSnapshot.Role.STORAGE)), budget).ok().toOptional().orElseThrow();
        assertEquals(0, budget.reservedBytes());
        return new StorageStockGroup.Source(dimension, point, snapshot);
    }

    @Test
    void combinesOnlyFullyAuthorizedSourcesAndRechecksBeforePublication() {
        var scopeChecks = new AtomicInteger();
        var sourceChecks = new AtomicInteger();
        var reads = new AtomicInteger();
        var group = StorageStockCapture.capture(discovery(List.of(A, B)), zone -> {
            assertEquals(ZONE, zone);
            scopeChecks.incrementAndGet();
            return true;
        }, point -> {
            sourceChecks.incrementAndGet();
            return true;
        }, point -> {
            assertEquals(2, sourceChecks.get());
            reads.incrementAndGet();
            return some(source(WORLD, point));
        }).ok().toOptional().orElseThrow();
        assertEquals(2, scopeChecks.get());
        assertEquals(4, sourceChecks.get());
        assertEquals(2, reads.get());
        assertEquals(6, group.available(STONE).toOptional().orElseThrow());
        var empty = StorageStockCapture.capture(discovery(List.of()), ignored -> true,
                point -> fail("empty permission check"), point -> fail("empty read"))
                .ok().toOptional().orElseThrow();
        assertEquals(0, empty.available(STONE).toOptional().orElseThrow());
        var points = java.util.stream.IntStream.range(0, StorageStockGroup.MAX_SOURCES)
                .mapToObj(x -> new BlockPoint(x, 64, 0)).toList();
        assertEquals(StorageStockGroup.MAX_SOURCES * 3,
                StorageStockCapture.capture(discovery(points), ignored -> true, ignored -> true,
                        point -> some(source(WORLD, point))).ok().toOptional().orElseThrow()
                        .available(STONE).toOptional().orElseThrow());
    }

    @Test
    void rejectsMalformedOrUnauthorizedSetBeforeReading() {
        StorageStockCapture.Reader forbidden = point -> fail("invalid set reached inventory");
        assertTrue(StorageStockCapture.capture(discovery(Collections.nCopies(StorageStockGroup.MAX_SOURCES + 1, A)),
                ignored -> true, ignored -> true, forbidden).isErrAnd(StorageStockCapture.Admission.LIMIT::equals));
        assertTrue(StorageStockCapture.capture(discovery(List.of(new BlockPoint(-1, 64, 0))),
                ignored -> true, ignored -> true, forbidden).isErrAnd(StorageStockCapture.Admission.POSITION::equals));
        assertTrue(StorageStockCapture.capture(discovery(List.of(A, A)), ignored -> true, ignored -> true, forbidden)
                .isErrAnd(StorageStockCapture.Admission.DUPLICATE::equals));
        assertTrue(StorageStockCapture.capture(discovery(List.of(A, B)), ignored -> false,
                point -> fail("stale scope"), forbidden).isErrAnd(StorageStockCapture.Admission.STALE::equals));
        assertEquals(new StorageStockCapture.SourceRejected(B, StorageStockCapture.Reason.DENIED),
                StorageStockCapture.capture(discovery(List.of(A, B)), ignored -> true, A::equals, forbidden)
                        .err().toOptional().orElseThrow());
        assertThrows(NullPointerException.class, () -> StorageStockCapture.capture(null, ignored -> true, A::equals, forbidden));
        assertThrows(NullPointerException.class, () -> StorageStockCapture.capture(discovery(List.of()), null, A::equals, forbidden));
        assertThrows(NullPointerException.class, () -> StorageStockCapture.capture(discovery(List.of()), ignored -> true, null, forbidden));
        assertThrows(NullPointerException.class, () -> StorageStockCapture.capture(discovery(List.of()), ignored -> true, A::equals, null));
    }

    @Test
    void refusesUnavailableMismatchedOrRevokedSourcesWithoutPartialResult() {
        var discovery = discovery(List.of(A, B));
        assertEquals(new StorageStockCapture.SourceRejected(B, StorageStockCapture.Reason.UNAVAILABLE),
                StorageStockCapture.capture(discovery, ignored -> true, ignored -> true,
                        point -> point.equals(A) ? some(source(WORLD, point)) : none())
                        .err().toOptional().orElseThrow());
        for (var wrong : List.of(source(OTHER, A), source(WORLD, B))) {
            assertEquals(new StorageStockCapture.SourceRejected(A, StorageStockCapture.Reason.MISMATCH),
                    StorageStockCapture.capture(discovery, ignored -> true, ignored -> true,
                            point -> some(wrong)).err().toOptional().orElseThrow());
        }
        var scopeChecks = new AtomicInteger();
        assertTrue(StorageStockCapture.capture(discovery, ignored -> scopeChecks.incrementAndGet() == 1,
                ignored -> true, point -> some(source(WORLD, point)))
                .isErrAnd(StorageStockCapture.Admission.STALE::equals));
        var checks = new AtomicInteger();
        assertEquals(new StorageStockCapture.SourceRejected(B, StorageStockCapture.Reason.DENIED),
                StorageStockCapture.capture(discovery, ignored -> true, point -> checks.incrementAndGet() < 4,
                        point -> some(source(WORLD, point))).err().toOptional().orElseThrow());
        assertThrows(NullPointerException.class, () -> StorageStockCapture.capture(discovery,
                ignored -> true, ignored -> true, point -> null));
    }
}
