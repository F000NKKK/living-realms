package io.github.f000nkkk.livingrealms.core.spatial;

import java.lang.management.ManagementFactory;
import java.lang.ref.Reference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import com.sun.management.HotSpotDiagnosticMXBean;
import io.github.f000nkkk.livingrealms.foundation.diagnostics.JvmMemorySnapshot;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;

/** Headless lifecycle diagnostics; never part of a game tick or loader artifact. */
public final class SpatialMemoryProfile {

    private static final NamespacedId WORLD = new NamespacedId("profile", "world");
    private static final NamespacedId TYPE = new NamespacedId("profile", "zone");
    private static final UUID OWNER = new UUID(1, 0);
    private static final int GRID_WIDTH = 128;
    private static final int CELL_SIZE = 16;
    private static final int MAX_PROFILE_ZONES = 100_000;
    private static final int MAX_CYCLES = 100;
    private static final int MAX_PAUSE_SECONDS = 600;
    private static final int WARMUP_QUERIES = 1_000;
    private static final int WORK_QUERIES = 10_000;

    private final int zones;
    private final int pauseSeconds;
    private final Path dumpDirectory;
    private final SpatialNativeProfile nativeProfile;
    private final Cuboid world;
    private final MemoryBudget budget;
    private long checksum;
    private final Consumer<SpatialZone> visitor = this::accumulate;

    private SpatialMemoryProfile(int zones, int pauseSeconds, Path dumpDirectory, SpatialNativeProfile nativeProfile) {
        this.zones = zones;
        this.pauseSeconds = pauseSeconds;
        this.dumpDirectory = dumpDirectory;
        this.nativeProfile = nativeProfile;
        int height = (zones + GRID_WIDTH - 1) / GRID_WIDTH;
        world = new Cuboid(new BlockPoint(0, 0, 0),
                new BlockPoint(GRID_WIDTH * CELL_SIZE - 1, 0, height * CELL_SIZE - 1));
        budget = new MemoryBudget(SpatialZoneRegistry.indexMemoryBytes(zones));
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3 && args.length != 4) {
            throw new IllegalArgumentException("Expected zones, cycles, pause seconds, optional heap dump directory");
        }
        int zones = Integer.parseInt(args[0]);
        int cycles = Integer.parseInt(args[1]);
        int pause = Integer.parseInt(args[2]);
        if (zones <= 0 || zones > MAX_PROFILE_ZONES || cycles <= 0 || cycles > MAX_CYCLES
                || pause < 0 || pause > MAX_PAUSE_SECONDS) {
            throw new IllegalArgumentException("Profile arguments outside trusted bounds");
        }
        Path dumps = args.length == 4 ? Files.createDirectories(Path.of(args[3]).toAbsolutePath()) : null;
        var nativeDirectory = System.getProperty(SpatialNativeProfile.DIRECTORY_PROPERTY);
        var nativeProfile = nativeDirectory == null ? null : new SpatialNativeProfile(Path.of(nativeDirectory));
        var profile = new SpatialMemoryProfile(zones, pause, dumps, nativeProfile);
        System.out.printf("pid=%d java=%s zones=%d cycles=%d%n", ProcessHandle.current().pid(),
                System.getProperty("java.version"), zones, cycles);
        profile.checkpoint(0, "baseline");
        for (int cycle = 1; cycle <= cycles; cycle++) {
            profile.runCycle(cycle);
            profile.checkpoint(cycle, "released");
        }
    }

    private void runCycle(int cycle) throws Exception {
        var registry = SpatialZoneRegistry.create(Map.of(WORLD, world),
                Map.of(TYPE, new ZoneType(TYPE, false)), zones, world.volume(), budget)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        try (registry) {
            assertBudget(budget.capacityBytes(), 2);
            checkpoint(cycle, "empty-registry");
            for (int i = 0; i < zones; i++) {
                var point = point(i);
                registry.create(OWNER, new UUID(0, i), new ZoneDefinition(WORLD, TYPE, new Cuboid(point, point)))
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
            }
            query(registry, WARMUP_QUERIES);
            checkpoint(cycle, "populated");
            query(registry, WORK_QUERIES);
            long expected = (long) zones * (zones + 1) / 2;
            checksum = 0;
            registry.visitIntersecting(WORLD, world, visitor);
            if (checksum != expected) {
                throw new AssertionError("Broad traversal checksum mismatch");
            }
            checkpoint(cycle, "after-workload");
        }
        assertBudget(0, 0);
        checkpoint(cycle, "closed-reachable");
        // Keep the closed registry alive during the optional live heap dump.
        Reference.reachabilityFence(registry);
    }

    private BlockPoint point(int index) {
        return new BlockPoint(index % GRID_WIDTH * CELL_SIZE, 0, index / GRID_WIDTH * CELL_SIZE);
    }

    private void query(SpatialZoneRegistry registry, int iterations) {
        for (int i = 0; i < iterations; i++) {
            int index = i % zones;
            var point = point(index);
            checksum = 0;
            registry.visitIntersecting(WORLD, new Cuboid(point, point), visitor);
            if (checksum != index + 1L) {
                throw new AssertionError("Local traversal checksum mismatch");
            }
        }
    }

    private void accumulate(SpatialZone zone) {
        checksum += zone.id().getLeastSignificantBits() + 1;
    }

    private void assertBudget(long reserved, long tokens) {
        var snapshot = budget.snapshot();
        if (snapshot.reservedBytes() != reserved || snapshot.activeReservations() != tokens) {
            throw new AssertionError("Unexpected LRMS lifecycle accounting: " + snapshot);
        }
    }

    private void checkpoint(int cycle, String phase) throws Exception {
        if (dumpDirectory != null) {
            var destination = dumpDirectory.resolve("cycle-" + cycle + "-" + phase + ".hprof");
            ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class)
                    .dumpHeap(destination.toString(), true);
        }
        var memory = JvmMemorySnapshot.capture();
        var logical = budget.snapshot();
        System.out.printf("cycle=%d phase=%s reserved=%d tokens=%d peak=%d heapUsed=%d heapCommitted=%d nonHeapUsed=%d%n",
                cycle, phase, logical.reservedBytes(), logical.activeReservations(), logical.peakBytes(),
                memory.heap().getUsed(), memory.heap().getCommitted(), memory.nonHeap().getUsed());
        System.out.flush();
        if (nativeProfile != null) {
            nativeProfile.capture(cycle, phase);
        }
        if (pauseSeconds > 0) {
            Thread.sleep(Duration.ofSeconds(pauseSeconds));
        }
    }
}
