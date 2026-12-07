package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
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
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import org.openjdk.jmh.annotations.*;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Synthetic preconverted states: excludes Minecraft chunk access and network/UI costs. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class KnowledgeCaptureBenchmark {

    private static final NamespacedId WORLD = new NamespacedId("benchmark", "world");
    private static final NamespacedId TYPE = new NamespacedId("benchmark", "road");
    private static final UUID OWNER = new UUID(0, 1);
    private static final UUID ZONE = new UUID(0, 2);
    private static final Predicate<SpatialZone> VISIBLE = zone -> true;

    @Param({"64", "512", "4096"})
    public int blocks;

    @Param({"1", "16"})
    public int paletteSize;

    private SpatialZoneRegistry registry;
    private PlayerZoneAccess access;
    private SpatialZone source;
    private RealmZoneTargets.Target target;
    private MemoryBudget budget;
    private BlockSample.Reader reader;
    private BlockSample.Reader missingLast;
    private SampleCaptureService.CaptureFailure missing;
    private SampleCaptureService.StoreFailure duplicate;

    @Setup
    public void setup() {
        var bounds = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(blocks - 1, 0, 0));
        registry = new SpatialZoneRegistry(Map.of(WORLD, bounds), Map.of(TYPE, new ZoneType(TYPE, false)), 1, blocks);
        access = new PlayerZoneAccess(registry, OWNER, WORLD);
        source = access.create(ZONE, TYPE, bounds).unwrapOrElse(error -> { throw new AssertionError(error); });
        target = new RealmZoneTargets.Target(source.id(), WORLD, source.revision());
        budget = new MemoryBudget(2L * blocks * Integer.BYTES);
        List<Option<SampleBlockState>> states = new ArrayList<>(paletteSize);
        for (int i = 0; i < paletteSize; i++) {
            states.add(some(new SampleBlockState(new NamespacedId("benchmark", "block"),
                    Map.of("variant", Integer.toString(i)))));
        }
        reader = (x, y, z) -> states.get(x % paletteSize);
        missingLast = (x, y, z) -> x == blocks - 1 ? none() : reader.read(x, y, z);
        missing = new SampleCaptureService.CaptureFailure(
                new SampleCaptureGate.CaptureFailure(BlockSample.CaptureError.BLOCK_UNAVAILABLE));
        duplicate = new SampleCaptureService.StoreFailure(SampleRepository.StoreError.STALE_REVISION);
        // Verify palette indexing independently from the timed methods.
        try (var sample = capture()) {
            for (int i = 0; i < blocks; i++) {
                if (!states.get(i % paletteSize).isSomeAnd(sample.stateAt(i)::equals)) {
                    throw new AssertionError("Unexpected captured state");
                }
            }
        }
        assertReleased();
    }

    private BlockSample capture() {
        return BlockSample.capture(source, reader, blocks, paletteSize, budget)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private SampleCaptureService service() {
        return new SampleCaptureService(budget, blocks, blocks * 2, paletteSize, 1);
    }

    @Benchmark
    public SampleBlockState captureAndClose() {
        SampleBlockState last;
        try (var sample = capture()) {
            last = sample.stateAt(blocks - 1);
        }
        assertReleased();
        return last;
    }

    @Benchmark
    public SpatialZone publishAndClose() {
        SpatialZone published;
        try (var service = service()) {
            published = service.capture(access, target, VISIBLE, reader)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertStored();
        }
        assertReleased();
        return published;
    }

    @Benchmark
    public boolean lateFailure() {
        try (var service = service()) {
            if (!service.capture(access, target, VISIBLE, missingLast).isErrAnd(missing::equals)) {
                throw new AssertionError("Expected unavailable block");
            }
            assertReleased();
        }
        assertReleased();
        return true;
    }

    @Benchmark
    public boolean duplicateCycle() {
        try (var service = service()) {
            if (!service.capture(access, target, VISIBLE, reader).isOkAnd(source::equals)
                    || !service.capture(access, target, VISIBLE, reader).isErrAnd(duplicate::equals)) {
                throw new AssertionError("Expected duplicate refusal");
            }
            assertStored();
        }
        assertReleased();
        return true;
    }

    private void assertStored() {
        if (budget.reservedBytes() != (long) blocks * Integer.BYTES) {
            throw new AssertionError("Unexpected retained logical sample budget");
        }
    }

    private void assertReleased() {
        if (budget.reservedBytes() != 0L || budget.snapshot().activeReservations() != 0L) {
            throw new AssertionError("Sample budget leaked");
        }
    }

    @TearDown
    public void tearDown() {
        try {
            assertReleased();
        } finally {
            registry.close();
        }
    }
}
