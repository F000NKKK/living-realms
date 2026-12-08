package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneType;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;

import static org.junit.jupiter.api.Assertions.*;

/** Test-classpath only; never included in loader artifacts or registered as a game command. */
public final class ServerZoneSmokeFixture {
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId ROAD = id("roadway");
    private static final NamespacedId HOME = id("residential");
    private static final UUID OWNER = new UUID(0, 100);
    private static final UUID STRANGER = new UUID(0, 200);
    private static final UUID ROAD_ID = new UUID(0, 1);
    private static final UUID HOME_ID = new UUID(0, 2);
    private static final Cuboid ORIGINAL = box(-4, 0, -3, 4, 0, 3);
    private static final Cuboid EDITED = box(-5, 0, -3, 5, 0, 3);
    private static final Cuboid HOME_BOUNDS = box(10, 0, 10, 12, 2, 12);
    private static final int CAPACITY = 8;
    private static final long MAX_VOLUME = 10000;
    private static final Map<NamespacedId, Cuboid> DIMENSIONS = Map.of(WORLD,
            box(-100, -64, -100, 100, 319, 100));
    private static final Map<NamespacedId, ZoneType> TYPES = Map.of(
            ROAD, new ZoneType(id("infrastructure"), false),
            HOME, new ZoneType(id("functional"), true));

    private ServerZoneSmokeFixture() {}

    private static NamespacedId id(String path) {
        return new NamespacedId(LivingRealmsCore.MOD_ID, path);
    }

    private static Cuboid box(int x, int y, int z, int endX, int endY, int endZ) {
        return new Cuboid(new BlockPoint(x, y, z), new BlockPoint(endX, endY, endZ));
    }

    private static MemoryBudget budget() {
        return new MemoryBudget(SpatialZoneRegistry.indexMemoryBytes(CAPACITY));
    }

    private static WorldZoneSession open(Path path, MemoryBudget budget) throws IOException {
        return WorldZoneSession.open(path, DIMENSIONS, TYPES, CAPACITY, MAX_VOLUME, budget);
    }

    static void seed(Path path) throws IOException {
        if (Files.exists(path)) {
            throw new IOException("Refusing to overwrite an existing zone archive");
        }
        var budget = budget();
        var staging = new MemoryBudget(WorldZoneSession.checkpointMemoryBytes(CAPACITY));
        var sampleBudget = new MemoryBudget(0);
        var knowledgePath = path.resolveSibling("livingrealms-knowledge.lrkr");
        try (var session = open(path, budget);
                var samples = SampleCaptureService.open(knowledgePath, session, sampleBudget,
                        SampleArchiveCodec.MAX_BLOCKS).ok().toOptional().orElseThrow()) {
            var coordinator = new WorldCheckpoint(session, samples, knowledgePath, staging);
            var owner = session.access(OWNER, WORLD);
            var road = owner.create(ROAD_ID, ROAD, ORIGINAL)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertTrue(coordinator.requestLatest().isOk());
            var home = owner.create(HOME_ID, HOME, HOME_BOUNDS);
            assertTrue(home.isOk());
            assertTrue(owner.edit(ROAD_ID, road.revision(), ROAD, EDITED).isOk());
            assertTrue(session.isDirty());
            assertTrue(coordinator.requestLatest().isOk());
            assertTrue(coordinator.awaitPending().isOk());
            assertTrue(coordinator.awaitPending().isOk());
            coordinator.finish();
            assertFalse(session.isDirty());
            assertEquals(0L, staging.reservedBytes());
        }
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, budget.snapshot().activeReservations());
        assertEquals(0L, sampleBudget.reservedBytes());
        assertEquals(0L, staging.snapshot().activeReservations());
        assertEquals(WorldZoneSession.checkpointMemoryBytes(2), staging.peakBytes());
        verify(path);
    }

    static void verify(Path path) throws IOException {
        assertTrue(Files.isRegularFile(path), "Missing seeded archive");
        var budget = budget();
        try (var session = open(path, budget)) {
            assertEquals(2, session.zoneCount());
            assertEquals(new Revision(3), session.revision());
            assertFalse(session.isDirty());
            var owner = session.access(OWNER, WORLD);
            var road = owner.inspect(ROAD_ID).toOptional().orElseThrow();
            var home = owner.inspect(HOME_ID).toOptional().orElseThrow();
            assertEquals(OWNER, road.owner());
            assertEquals(WORLD, road.definition().dimension());
            assertEquals(ROAD, road.definition().type());
            assertEquals(EDITED, road.definition().bounds());
            assertEquals(new Revision(3), road.revision());
            assertEquals(new Revision(3), road.geometryRevision());
            assertEquals(Revision.INITIAL, road.contentRevision());
            assertEquals(OWNER, home.owner());
            assertEquals(HOME, home.definition().type());
            assertEquals(HOME_BOUNDS, home.definition().bounds());
            assertEquals(new Revision(2), home.revision());
            assertEquals(1, owner.intersecting(EDITED).size());
            var stranger = session.access(STRANGER, WORLD);
            assertTrue(stranger.inspect(ROAD_ID).isNone());
            assertTrue(stranger.intersecting(EDITED).isEmpty());
            assertTrue(stranger.remove(ROAD_ID, road.revision()).isErr());
            assertTrue(owner.edit(ROAD_ID, new Revision(1), ROAD, ORIGINAL).isErr());
            assertFalse(session.isDirty());
        }
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, budget.snapshot().activeReservations());
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 2 || !args[0].equals("seed")) {
            throw new IllegalArgumentException("Expected seed and a new archive path");
        }
        seed(Path.of(args[1]));
        System.out.println("Living Realms zone fixture verified: zones=2, revision=3");
    }
}
