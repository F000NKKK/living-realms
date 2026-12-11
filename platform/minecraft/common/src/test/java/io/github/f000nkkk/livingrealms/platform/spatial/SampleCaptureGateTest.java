package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.knowledge.BlockSample;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleBlockState;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneType;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SampleCaptureGateTest {

    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId OTHER = new NamespacedId("test", "other");
    private static final NamespacedId ROAD = new NamespacedId("test", "road");
    private static final UUID OWNER = new UUID(0, 100);
    private static final UUID STRANGER = new UUID(0, 200);
    private static final UUID ID = new UUID(0, 1);
    private static final UUID BIG_ID = new UUID(0, 2);
    private static final Cuboid SMALL = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(1, 0, 0));
    private static final Cuboid LARGE = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(2, 0, 0));
    private static final SampleBlockState STONE = new SampleBlockState(new NamespacedId("test", "stone"), Map.of());
    private static final Predicate<SpatialZone> VISIBLE = zone -> true;
    private static final BlockSample.Reader READ = (x, y, z) -> some(STONE);
    private static final BlockSample.Reader MUST_NOT_READ = (x, y, z) -> { throw new AssertionError(); };

    private static SpatialZoneRegistry registry() {
        return new SpatialZoneRegistry(Map.of(WORLD, LARGE, OTHER, LARGE),
                Map.of(ROAD, new ZoneType(ROAD, false)), 4, LARGE.volume());
    }

    private static SpatialZone create(PlayerZoneAccess access, UUID id, Cuboid bounds) {
        return access.create(id, ROAD, bounds).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static RealmZoneTargets.Target target(SpatialZone zone) {
        return new RealmZoneTargets.Target(zone.id(), zone.definition().dimension(), zone.revision());
    }

    @Test
    void authorizationAndRevisionPrecedeWorldReadsAndQuota() {
        try (var registry = registry()) {
            var access = new PlayerZoneAccess(registry, OWNER, WORLD);
            var stranger = new PlayerZoneAccess(registry, STRANGER, WORLD);
            var other = new PlayerZoneAccess(registry, OWNER, OTHER);
            var source = create(access, ID, SMALL);
            var big = create(access, BIG_ID, LARGE);
            var expected = target(source);
            var budget = new MemoryBudget(8);
            var gate = new SampleCaptureGate(budget, 2, 2, 1);
            var absent = SampleCaptureGate.AdmissionError.NOT_FOUND;
            assertTrue(gate.capture(stranger, expected, VISIBLE, MUST_NOT_READ).isErrAnd(absent::equals));
            assertTrue(gate.capture(other, expected, VISIBLE, MUST_NOT_READ).isErrAnd(absent::equals));
            assertTrue(gate.capture(access, expected, zone -> false, MUST_NOT_READ).isErrAnd(absent::equals));
            var wrongDimension = new RealmZoneTargets.Target(ID, OTHER, source.revision());
            assertTrue(gate.capture(access, wrongDimension, VISIBLE, MUST_NOT_READ).isErrAnd(absent::equals));
            var stale = new RealmZoneTargets.Target(ID, WORLD, Revision.INITIAL);
            assertTrue(gate.capture(access, stale, VISIBLE, MUST_NOT_READ)
                    .isErrAnd(SampleCaptureGate.AdmissionError.STALE_REVISION::equals));
            assertTrue(gate.capture(access, target(big), VISIBLE, MUST_NOT_READ)
                    .isErrAnd(SampleCaptureGate.AdmissionError.VOLUME_EXCEEDED::equals));
            try (var sample = gate.capture(access, expected, VISIBLE, READ)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                assertSame(source, sample.source());
                assertEquals(2, sample.blockCount());
                assertEquals(8L, budget.reservedBytes());
            }
            assertEquals(0L, budget.reservedBytes());
            assertTrue(gate.capture(access, expected, VISIBLE, MUST_NOT_READ)
                    .isErrAnd(SampleCaptureGate.AdmissionError.TICK_CAPACITY::equals));
            gate.nextTick();
            try (var sample = gate.capture(access, expected, VISIBLE, READ)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                assertEquals(STONE, sample.stateAt(1));
            }
        }
    }

    @Test
    void failedAttemptsConsumeQuotaAndChangedSourcesCannotPublish() {
        try (var registry = registry()) {
            var access = new PlayerZoneAccess(registry, OWNER, WORLD);
            var source = create(access, ID, SMALL);
            var expected = target(source);
            var budget = new MemoryBudget(8);
            var gate = new SampleCaptureGate(budget, 2, 4, 1);
            var missing = new SampleCaptureGate.CaptureFailure(BlockSample.CaptureError.BLOCK_UNAVAILABLE);
            assertTrue(gate.capture(access, expected, VISIBLE, (x, y, z) -> none()).isErrAnd(missing::equals));
            assertEquals(0L, budget.reservedBytes());
            var reads = new AtomicInteger();
            assertTrue(gate.capture(access, expected, VISIBLE, (x, y, z) -> {
                if (reads.getAndIncrement() == 0) {
                    assertTrue(access.refresh(ID, source.revision()).isOk());
                }
                return some(STONE);
            }).isErrAnd(SampleCaptureGate.AdmissionError.SOURCE_CHANGED::equals));
            assertEquals(2, reads.get());
            assertEquals(0L, budget.reservedBytes());
            var latest = access.inspect(ID).unwrapOrElse(() -> { throw new AssertionError(); });
            assertTrue(gate.capture(access, target(latest), VISIBLE, MUST_NOT_READ)
                    .isErrAnd(SampleCaptureGate.AdmissionError.TICK_CAPACITY::equals));
            gate.nextTick();
            var checks = new AtomicInteger();
            assertTrue(gate.capture(access, target(latest), zone -> checks.getAndIncrement() == 0, READ)
                    .isErrAnd(SampleCaptureGate.AdmissionError.SOURCE_CHANGED::equals));
            assertEquals(0L, budget.reservedBytes());
            var publicationChecks = new AtomicInteger();
            assertThrows(IllegalStateException.class, () -> gate.capture(access, target(latest), zone -> {
                if (publicationChecks.getAndIncrement() == 0) {
                    return true;
                }
                throw new IllegalStateException("fixture");
            }, READ));
            assertEquals(2, publicationChecks.get());
            assertEquals(0L, budget.reservedBytes());
        }
    }

    @Test
    void sharedQuotaMemoryRefusalOwnerAndReentryContracts() throws InterruptedException {
        try (var registry = registry()) {
            var access = new PlayerZoneAccess(registry, OWNER, WORLD);
            var expected = target(create(access, ID, SMALL));
            var secondAccess = new PlayerZoneAccess(registry, STRANGER, OTHER);
            var second = target(create(secondAccess, BIG_ID, SMALL));
            var budget = new MemoryBudget(8);
            var gate = new SampleCaptureGate(budget, 2, 4, 1);
            try (var sample = gate.capture(access, expected, VISIBLE, READ)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                var refused = new SampleCaptureGate.CaptureFailure(BlockSample.CaptureError.MEMORY_CAPACITY);
                assertTrue(gate.capture(secondAccess, second, VISIBLE, MUST_NOT_READ).isErrAnd(refused::equals));
                assertTrue(gate.capture(secondAccess, second, VISIBLE, MUST_NOT_READ)
                        .isErrAnd(SampleCaptureGate.AdmissionError.TICK_CAPACITY::equals));
                assertEquals(2, sample.blockCount());
            }
            gate.nextTick();
            assertThrows(IllegalStateException.class, () -> gate.capture(access, expected, VISIBLE, (x, y, z) -> {
                gate.nextTick();
                return some(STONE);
            }));
            assertEquals(0L, budget.reservedBytes());
            assertThrows(IllegalStateException.class, () -> gate.capture(access, expected, VISIBLE,
                    (x, y, z) -> { gate.capture(access, expected, VISIBLE, READ); return some(STONE); }));
            assertEquals(0L, budget.reservedBytes());
            gate.nextTick();
            var failures = new AtomicInteger();
            var worker = new Thread(() -> {
                try {
                    gate.nextTick();
                } catch (IllegalStateException expectedFailure) {
                    failures.incrementAndGet();
                }
            });
            worker.start();
            worker.join();
            assertEquals(1, failures.get());
            assertThrows(NullPointerException.class, () -> new SampleCaptureGate(null, 2, 4, 1));
            assertThrows(IllegalArgumentException.class, () -> new SampleCaptureGate(budget, 0, 4, 1));
            assertThrows(IllegalArgumentException.class, () -> new SampleCaptureGate(budget, 4, 2, 1));
            assertThrows(IllegalArgumentException.class, () -> new SampleCaptureGate(budget, 2, 4, 0));
            assertThrows(NullPointerException.class, () -> new SampleCaptureGate.CaptureFailure(null));
            assertThrows(NullPointerException.class, () -> gate.capture(null, expected, VISIBLE, READ));
            assertThrows(NullPointerException.class, () -> gate.capture(access, null, VISIBLE, READ));
            assertThrows(NullPointerException.class, () -> gate.capture(access, expected, null, READ));
            assertThrows(NullPointerException.class, () -> gate.capture(access, expected, VISIBLE, null));
        }
    }
}
