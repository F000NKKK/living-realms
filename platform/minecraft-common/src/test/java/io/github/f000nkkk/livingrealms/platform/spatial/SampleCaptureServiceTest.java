package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.knowledge.BlockSample;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleBlockState;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepository;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneType;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SampleCaptureServiceTest {

    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId ROAD = new NamespacedId("test", "road");
    private static final UUID OWNER = new UUID(0, 100);
    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final Cuboid BOUNDS = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(1, 0, 0));
    private static final SampleBlockState STONE = new SampleBlockState(new NamespacedId("test", "stone"), Map.of());
    private static final BlockSample.Reader READ = (x, y, z) -> some(STONE);
    private static final Predicate<SpatialZone> VISIBLE = zone -> true;

    private static SpatialZoneRegistry registry() {
        return new SpatialZoneRegistry(Map.of(WORLD, BOUNDS), Map.of(ROAD, new ZoneType(ROAD, false)), 2, 2);
    }

    private static RealmZoneTargets.Target target(SpatialZone zone) {
        return new RealmZoneTargets.Target(zone.id(), zone.definition().dimension(), zone.revision());
    }

    private static SpatialZone create(PlayerZoneAccess access, UUID id) {
        return access.create(id, ROAD, BOUNDS).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void publishesOnlyMetadataAndReleasesRefusedReplacedAndClosedSamples() {
        var parent = new MemoryBudget(32);
        var budget = parent.child(16);
        try (var registry = registry(); var service = new SampleCaptureService(budget, 2, 8, 1, 1)) {
            var access = new PlayerZoneAccess(registry, OWNER, WORLD);
            var first = create(access, FIRST);
            var second = create(access, SECOND);
            assertTrue(service.capture(access, target(first), VISIBLE, READ).isOkAnd(first::equals));
            assertEquals(8L, budget.reservedBytes());
            assertEquals(8L, parent.reservedBytes());
            var stale = new SampleCaptureService.StoreFailure(SampleRepository.StoreError.STALE_REVISION);
            assertTrue(service.capture(access, target(first), VISIBLE, READ).isErrAnd(stale::equals));
            var capacity = new SampleCaptureService.StoreFailure(SampleRepository.StoreError.CAPACITY);
            assertTrue(service.capture(access, target(second), VISIBLE, READ).isErrAnd(capacity::equals));
            assertEquals(8L, parent.reservedBytes());
            var revised = access.refresh(FIRST, first.revision())
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertTrue(service.capture(access, target(revised), VISIBLE, READ).isOkAnd(revised::equals));
            assertEquals(8L, parent.reservedBytes());
            var limit = new SampleCaptureService.CaptureFailure(SampleCaptureGate.AdmissionError.TICK_CAPACITY);
            assertTrue(service.capture(access, target(revised), VISIBLE, READ).isErrAnd(limit::equals));
            service.nextTick();
            var hidden = new SampleCaptureService.CaptureFailure(SampleCaptureGate.AdmissionError.NOT_FOUND);
            assertTrue(service.capture(access, target(revised), zone -> false, READ).isErrAnd(hidden::equals));
            assertEquals(1L, parent.snapshot().activeReservations());
        }
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, parent.reservedBytes());
        assertEquals(0L, parent.snapshot().activeReservations());
    }

    @Test
    void closesIdempotentlyAndRejectsReentryOrForeignThreadBeforeReading() throws InterruptedException {
        var budget = new MemoryBudget(16);
        try (var registry = registry(); var service = new SampleCaptureService(budget, 2, 4, 1, 1)) {
            var access = new PlayerZoneAccess(registry, OWNER, WORLD);
            var expected = target(create(access, FIRST));
            assertThrows(IllegalStateException.class, () -> service.capture(access, expected, VISIBLE,
                    (x, y, z) -> { service.close(); return some(STONE); }));
            assertEquals(0L, budget.reservedBytes());
            assertThrows(IllegalStateException.class, () -> service.capture(access, expected, VISIBLE,
                    (x, y, z) -> { service.nextTick(); return some(STONE); }));
            assertEquals(0L, budget.reservedBytes());
            service.nextTick();
            var failures = new AtomicInteger();
            var worker = new Thread(() -> {
                try {
                    service.close();
                } catch (IllegalStateException failure) {
                    failures.incrementAndGet();
                }
            });
            worker.start();
            worker.join();
            assertEquals(1, failures.get());
            assertTrue(service.capture(access, expected, VISIBLE, READ).isOk());
            service.close();
            service.close();
            assertEquals(0L, budget.reservedBytes());
            assertThrows(IllegalStateException.class, service::nextTick);
            assertThrows(IllegalStateException.class, () -> service.capture(access, expected, VISIBLE, READ));
            assertThrows(NullPointerException.class, () -> new SampleCaptureService.CaptureFailure(null));
            assertThrows(NullPointerException.class, () -> new SampleCaptureService.StoreFailure(null));
        }
    }
}
