package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.platform.ui.UiIngress;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneType;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class WorldZoneSessionTest {

    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId OTHER = new NamespacedId("test", "other");
    private static final NamespacedId ROAD = new NamespacedId("test", "road");
    private static final UUID PLAYER = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final UUID ZONE = new UUID(0, 3);
    private static final BlockPoint FIRST = new BlockPoint(3, 5, 7);
    private static final BlockPoint LAST = new BlockPoint(-2, 0, -3);
    private static final Cuboid BOUNDS = Cuboid.between(FIRST, LAST);
    private static final Map<NamespacedId, Cuboid> DIMENSIONS = Map.of(WORLD,
            new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100)));
    private static final Map<NamespacedId, ZoneType> TYPES = Map.of(ROAD, new ZoneType(ROAD, false));

    @TempDir
    Path directory;

    private static WorldZoneSession open(Path path) throws IOException {
        return WorldZoneSession.open(path, DIMENSIONS, TYPES, 8, 10000);
    }

    @Test
    void selectionIsBoundedNormalizedAndClearedOnDimensionChange() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new RealmSelection(0));
        var selection = new RealmSelection(1);
        assertFalse(selection.second(PLAYER, WORLD, LAST));
        assertTrue(selection.bounds(PLAYER, WORLD).isNone());
        assertTrue(selection.preview(PLAYER, WORLD).isNone());
        assertTrue(selection.first(PLAYER, WORLD, FIRST));
        assertFalse(selection.first(SECOND, WORLD, FIRST));
        assertTrue(selection.preview(PLAYER, WORLD).isSomeAnd(new Cuboid(FIRST, FIRST)::equals));
        assertTrue(selection.first(PLAYER, WORLD, FIRST));
        assertTrue(selection.bounds(PLAYER, WORLD).isNone());
        assertTrue(selection.second(PLAYER, WORLD, LAST));
        assertTrue(selection.bounds(PLAYER, WORLD).isSomeAnd(BOUNDS::equals));
        assertTrue(selection.preview(PLAYER, WORLD).isSomeAnd(BOUNDS::equals));
        assertFalse(selection.second(PLAYER, OTHER, LAST));
        assertTrue(selection.bounds(PLAYER, WORLD).isNone());
        assertTrue(selection.first(SECOND, WORLD, FIRST));
        assertTrue(selection.bounds(SECOND, OTHER).isNone());
        assertTrue(selection.first(PLAYER, OTHER, LAST));
        assertTrue(selection.second(PLAYER, OTHER, FIRST));
        assertTrue(selection.bounds(PLAYER, OTHER).isSomeAnd(BOUNDS::equals));
        var task = new FutureTask<>(() -> {
            assertThrows(IllegalStateException.class, () -> selection.first(PLAYER, OTHER, FIRST));
            assertThrows(IllegalStateException.class, () -> selection.second(PLAYER, OTHER, LAST));
            assertThrows(IllegalStateException.class, () -> selection.bounds(PLAYER, OTHER));
            assertThrows(IllegalStateException.class, () -> selection.preview(PLAYER, OTHER));
            assertThrows(IllegalStateException.class, () -> selection.retain(player -> false));
            return assertThrows(IllegalStateException.class, () -> selection.clear(PLAYER));
        });
        new Thread(task).start();
        task.get(5, TimeUnit.SECONDS);
        selection.clear(PLAYER);
        assertTrue(selection.bounds(PLAYER, OTHER).isNone());
        assertTrue(selection.first(SECOND, WORLD, LAST));
        selection.retain(SECOND::equals);
        assertFalse(selection.first(PLAYER, WORLD, FIRST));
        selection.retain(PLAYER::equals);
        assertTrue(selection.first(PLAYER, WORLD, FIRST));
    }

    @Test
    void dirtySaveReloadAndCorruptionNeverSilentlyResetWorld() throws IOException {
        var path = directory.resolve("zones.bin");
        var session = open(path);
        assertEquals(0, session.zoneCount());
        assertEquals(0L, session.revision().value());
        assertFalse(session.isDirty());
        session.save();
        assertFalse(Files.exists(path));
        var access = session.access(PLAYER, WORLD);
        var created = access.create(ZONE, ROAD, BOUNDS).unwrapOrElse(error -> { throw new AssertionError(error); });
        assertTrue(session.isDirty());
        session.save();
        assertFalse(session.isDirty());
        var loaded = open(path);
        assertFalse(loaded.isDirty());
        assertEquals(1, loaded.zoneCount());
        assertEquals(created.revision(), loaded.revision());
        assertTrue(loaded.access(PLAYER, WORLD).inspect(ZONE).isSomeAnd(created::equals));
        assertTrue(loaded.access(SECOND, WORLD).inspect(ZONE).isNone());
        assertThrows(IOException.class, () -> WorldZoneSession.open(path, DIMENSIONS, Map.of(), 8, 10000));
        Files.write(path, new byte[]{1, 2, 3});
        assertThrows(IOException.class, () -> open(path));
        assertEquals(3, Files.size(path));
    }

    @Test
    void autosaveUsesTickCadenceAndRetriesOnlyAtNextInterval() throws IOException {
        assertThrows(IllegalArgumentException.class, () -> new ZoneAutosave(0));
        assertThrows(IllegalArgumentException.class, () -> new ZoneAutosave(-1));
        assertEquals(1200, ZoneAutosave.DEFAULT_INTERVAL_TICKS);
        var folder = directory.resolve("autosave");
        var path = folder.resolve("zones.bin");
        var session = open(path);
        var autosave = new ZoneAutosave(3);
        // Clean session does not attempt I/O even when parent is absent.
        autosave.tick(session);
        autosave.tick(session);
        autosave.tick(session);
        assertFalse(Files.exists(path));
        assertTrue(session.access(PLAYER, WORLD).create(ZONE, ROAD, BOUNDS).isOk());
        autosave.tick(session);
        autosave.tick(session);
        assertFalse(Files.exists(path));
        assertThrows(IOException.class, () -> autosave.tick(session));
        assertTrue(session.isDirty());
        Files.createDirectory(folder);
        autosave.tick(session);
        autosave.tick(session);
        assertFalse(Files.exists(path));
        autosave.tick(session);
        assertFalse(session.isDirty());
        assertTrue(open(path).access(PLAYER, WORLD).inspect(ZONE).isSome());
        // A clean interval does not rewrite a deliberately removed archive.
        Files.delete(path);
        autosave.tick(session);
        autosave.tick(session);
        autosave.tick(session);
        assertFalse(Files.exists(path));
    }

    @Test
    void confirmedEditPersistsBothDraftValues() throws IOException {
        var path = directory.resolve("confirmed-edit.bin");
        var alternative = new NamespacedId("test", "residential");
        var catalog = Map.of(ROAD, new ZoneType(ROAD, false), alternative, new ZoneType(alternative, true));
        var session = WorldZoneSession.open(path, DIMENSIONS, catalog, 8, 10000);
        var access = session.access(PLAYER, WORLD);
        var original = access.create(ZONE, ROAD, BOUNDS)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        session.save();
        var targets = new RealmZoneTargets(1);
        assertTrue(targets.set(PLAYER, original));
        assertTrue(targets.setDraftType(PLAYER, WORLD, alternative, catalog.keySet()));
        var editedBounds = Cuboid.between(FIRST, FIRST);
        var edited = targets.confirm(PLAYER, WORLD, access, editedBounds, zone -> true)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        assertTrue(session.isDirty());
        session.save();
        assertFalse(session.isDirty());
        var loaded = WorldZoneSession.open(path, DIMENSIONS, catalog, 8, 10000);
        assertTrue(loaded.access(PLAYER, WORLD).inspect(ZONE).isSomeAnd(edited::equals));
        assertEquals(alternative, edited.definition().type());
        assertEquals(editedBounds, edited.definition().bounds());
    }

    @Test
    void worldAndIngressShareParentBudgetAcrossOpenSaveAndShutdown() throws IOException {
        long spatialBytes = SpatialZoneRegistry.indexMemoryBytes(8);
        var root = new MemoryBudget(spatialBytes + 4096);
        var spatial = root.child(spatialBytes);
        var network = root.child(4096);
        var path = directory.resolve("shared-budget.bin");
        try (var ingress = UiIngress.create(4, network).ok().toOptional().orElseThrow()) {
            long networkBytes = network.reservedBytes();
            assertTrue(networkBytes > 0);
            assertThrows(IOException.class, () -> WorldZoneSession.open(path, DIMENSIONS, TYPES, 8, 10000,
                    root.child(spatialBytes - 1)));
            assertEquals(networkBytes, root.reservedBytes());
            try (var session = WorldZoneSession.open(path, DIMENSIONS, TYPES, 8, 10000, spatial)) {
                assertEquals(networkBytes + spatialBytes, root.reservedBytes());
                assertEquals(3L, root.snapshot().activeReservations());
                assertTrue(session.access(PLAYER, WORLD).create(ZONE, ROAD, BOUNDS).isOk());
                assertTrue(ingress.admit(PLAYER));
                session.save();
            }
            assertEquals(networkBytes, root.reservedBytes());
            assertThrows(IOException.class, () -> WorldZoneSession.open(path, DIMENSIONS, Map.of(), 8, 10000, spatial));
            assertEquals(networkBytes, root.reservedBytes());
            try (var reopened = WorldZoneSession.open(path, DIMENSIONS, TYPES, 8, 10000, spatial)) {
                assertTrue(reopened.access(PLAYER, WORLD).inspect(ZONE).isSome());
                assertEquals(networkBytes + spatialBytes, root.reservedBytes());
            }
            assertEquals(networkBytes, root.reservedBytes());
        }
        assertEquals(0L, root.reservedBytes());
        assertEquals(0L, root.snapshot().activeReservations());
        assertThrows(NullPointerException.class, () -> WorldZoneSession.open(path, DIMENSIONS, TYPES, 8, 10000, null));
    }

    @Test
    void closeReleasesRegistryAndAllowsExplicitReopen() throws IOException {
        var path = directory.resolve("closed.bin");
        var session = open(path);
        var access = session.access(PLAYER, WORLD);
        assertTrue(access.create(ZONE, ROAD, BOUNDS).isOk());
        session.save();
        session.close();
        session.close();
        assertThrows(IllegalStateException.class, session::isDirty);
        assertThrows(IllegalStateException.class, () -> access.inspect(ZONE));
        try (var reopened = open(path)) {
            assertTrue(reopened.access(PLAYER, WORLD).inspect(ZONE).isSome());
        }
    }

    @Test
    void detachedCheckpointChargesBeforeCopyAndRollsBackOnConstructionFailure() throws IOException {
        var path = directory.resolve("snapshot.bin");
        long bytes = WorldZoneSession.checkpointMemoryBytes(1);
        assertEquals(320L, bytes);
        assertEquals(64L, WorldZoneSession.checkpointMemoryBytes(0));
        assertEquals(25600064L, WorldZoneSession.checkpointMemoryBytes(100000));
        assertThrows(IllegalArgumentException.class, () -> WorldZoneSession.checkpointMemoryBytes(-1));
        var staging = new MemoryBudget(bytes);
        try (var session = open(path)) {
            assertTrue(session.prepareCheckpoint(staging).ok().toOptional().orElseThrow().isNone());
            assertThrows(NullPointerException.class, () -> session.prepareCheckpoint(null));
            var original = session.access(PLAYER, WORLD).create(ZONE, ROAD, BOUNDS).ok().toOptional().orElseThrow();
            assertTrue(session.prepareCheckpoint(new MemoryBudget(bytes - 1)).isErr());
            assertTrue(session.isDirty());
            try (var snapshot = session.prepareCheckpoint(staging).ok().toOptional().orElseThrow()
                    .toOptional().orElseThrow()) {
                assertEquals(bytes, staging.reservedBytes());
                assertEquals(1L, staging.snapshot().activeReservations());
                assertTrue(session.access(PLAYER, WORLD).remove(ZONE, original.revision()).isOk());
                assertEquals(original.revision(), snapshot.write());
                var persisted = io.github.f000nkkk.livingrealms.core.spatial.ZoneArchiveFile.load(path);
                assertEquals(java.util.List.of(original), persisted.zones());
                session.acknowledgeCheckpoint(persisted.revision());
                assertTrue(session.isDirty());
            }
            assertEquals(0L, staging.reservedBytes());
            try (var empty = session.prepareCheckpoint(staging).ok().toOptional().orElseThrow()
                    .toOptional().orElseThrow()) {
                assertEquals(64L, staging.reservedBytes());
                assertEquals(session.revision(), empty.write());
                assertTrue(io.github.f000nkkk.livingrealms.core.spatial.ZoneArchiveFile.load(path).zones().isEmpty());
                empty.close();
                assertEquals(0L, staging.reservedBytes());
                assertThrows(IllegalStateException.class, empty::write);
            }
            assertEquals(0L, staging.reservedBytes());
        }
        var reservation = staging.reserve(bytes).ok().toOptional().orElseThrow();
        assertThrows(IllegalStateException.class, () -> WorldZoneSession.Checkpoint.capture(path, reservation,
                () -> { throw new IllegalStateException("fixture"); }));
        assertEquals(0L, staging.reservedBytes());
        assertTrue(reservation.isClosed());
    }

    @Test
    void failedSaveRemainsDirtyUntilExplicitRetry() throws IOException {
        var folder = directory.resolve("missing");
        var path = folder.resolve("zones.bin");
        var session = open(path);
        assertTrue(session.access(PLAYER, WORLD).create(ZONE, ROAD, BOUNDS).isOk());
        assertThrows(IOException.class, session::save);
        assertTrue(session.isDirty());
        Files.createDirectory(folder);
        session.save();
        assertFalse(session.isDirty());
        assertTrue(open(path).access(PLAYER, WORLD).inspect(ZONE).isSome());
    }
}
