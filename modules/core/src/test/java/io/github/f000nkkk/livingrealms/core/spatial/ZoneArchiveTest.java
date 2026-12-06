package io.github.f000nkkk.livingrealms.core.spatial;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ZoneArchiveTest {

    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId TYPE = new NamespacedId("test", "road");
    private static final UUID OWNER = new UUID(7, 9);
    private static final UUID A = new UUID(1, 2);
    private static final UUID B = new UUID(3, 4);
    private static final Cuboid WORLD_BOUNDS = new Cuboid(new BlockPoint(-2048, -64, -2048),
            new BlockPoint(2048, 319, 2048));
    private static final Cuboid SMALL = new Cuboid(new BlockPoint(-17, 0, -16), new BlockPoint(0, 2, 0));
    private static final Cuboid WIDE = new Cuboid(new BlockPoint(-1024, 0, -1024), new BlockPoint(1024, 2, 1024));
    private static final Map<NamespacedId, Cuboid> DIMENSIONS = Map.of(WORLD, WORLD_BOUNDS);
    private static final Map<NamespacedId, ZoneType> TYPES = Map.of(TYPE, new ZoneType(TYPE, false));
    private static final long VOLUME = Long.MAX_VALUE;
    private static final int CAPACITY = 4;
    private static final int HEADER_COUNT = 16;
    private static final int HEADER_REVISION = 8;
    private static final int HEADER_VERSION = 4;

    @TempDir
    Path directory;

    private static SpatialZoneRegistry registry() {
        return new SpatialZoneRegistry(DIMENSIONS, TYPES, CAPACITY, VOLUME);
    }

    private static SpatialZoneRegistry restore(ZoneArchive archive) {
        return SpatialZoneRegistry.restore(archive, DIMENSIONS, TYPES, CAPACITY, VOLUME)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static SpatialZone zone(UUID id, Cuboid bounds, long current, long geometry, long content) {
        return new SpatialZone(id, OWNER, new ZoneDefinition(WORLD, TYPE, bounds),
                new Revision(current), new Revision(geometry), new Revision(content));
    }

    private static byte[] encode(ZoneArchive archive) throws IOException {
        var output = new ByteArrayOutputStream();
        ZoneArchiveCodec.write(output, archive);
        return output.toByteArray();
    }

    private static ZoneArchive decode(byte[] bytes) throws IOException {
        return ZoneArchiveCodec.read(new ByteArrayInputStream(bytes));
    }

    @Test
    void roundTripRebuildsBothIndexPathsAndPreservesHighWaterAfterDeletion() throws IOException {
        var registry = registry();
        var small = registry.create(OWNER, A, new ZoneDefinition(WORLD, TYPE, SMALL))
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var large = registry.create(OWNER, B, new ZoneDefinition(WORLD, TYPE, WIDE))
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var refreshed = registry.refresh(OWNER, A, small.revision())
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var path = directory.resolve("zones.bin");
        ZoneArchiveFile.save(path, registry.archive());
        assertEquals(registry.archive(), ZoneArchiveFile.load(path));
        var loaded = restore(ZoneArchiveFile.load(path));
        assertEquals(List.of(refreshed, large), loaded.intersecting(WORLD, SMALL));
        assertEquals(List.of(refreshed, large), loaded.intersecting(WORLD, WORLD_BOUNDS));
        assertEquals(registry.archive(), loaded.archive());
        assertTrue(loaded.remove(OWNER, A, refreshed.revision()).isOk());
        assertTrue(loaded.remove(OWNER, B, large.revision()).isOk());
        ZoneArchiveFile.save(path, loaded.archive());
        var empty = restore(ZoneArchiveFile.load(path));
        assertEquals(new Revision(5), empty.revision());
        assertEquals(List.of(), empty.snapshot());
        var recreated = empty.create(OWNER, A, small.definition()).unwrapOrElse(error -> { throw new AssertionError(error); });
        assertEquals(new Revision(6), recreated.revision());
        assertTrue(empty.remove(OWNER, A, small.revision()).isErrAnd(ZoneMutationError.STALE_REVISION::equals));
        try (var files = Files.list(directory)) {
            assertEquals(List.of(path), files.toList());
        }
    }

    private static void rejected(ZoneMutationError expected, ZoneArchive archive) {
        assertTrue(SpatialZoneRegistry.restore(archive, DIMENSIONS, TYPES, CAPACITY, VOLUME)
                .isErrAnd(expected::equals));
    }

    @Test
    void stagedRestoreRejectsInvalidMetadataAndConflicts() {
        var a = zone(A, SMALL, 1, 1, 0);
        var b = zone(B, WIDE, 2, 1, 2);
        rejected(ZoneMutationError.CAPACITY_EXCEEDED, new ZoneArchive(new Revision(4), Collections.nCopies(5, a)));
        rejected(ZoneMutationError.DUPLICATE_ID, new ZoneArchive(new Revision(4), List.of(a, a)));
        rejected(ZoneMutationError.INVALID_REVISION, new ZoneArchive(Revision.INITIAL, List.of(a)));
        rejected(ZoneMutationError.INVALID_REVISION, new ZoneArchive(new Revision(3), List.of(zone(A, SMALL, 1, 0, 1))));
        rejected(ZoneMutationError.INVALID_REVISION, new ZoneArchive(new Revision(3), List.of(zone(A, SMALL, 2, 2, 2))));
        rejected(ZoneMutationError.INVALID_REVISION, new ZoneArchive(new Revision(3), List.of(zone(A, SMALL, 3, 2, 1))));
        rejected(ZoneMutationError.INVALID_REVISION, new ZoneArchive(new Revision(3), List.of(a, zone(B, WIDE, 1, 1, 0))));
        var out = zone(A, new Cuboid(new BlockPoint(9999, 0, 0), new BlockPoint(9999, 0, 0)), 1, 1, 0);
        rejected(ZoneMutationError.OUT_OF_BOUNDS, new ZoneArchive(new Revision(3), List.of(out)));
        assertTrue(SpatialZoneRegistry.restore(new ZoneArchive(new Revision(3), List.of(a, b)), DIMENSIONS,
                Map.of(TYPE, new ZoneType(TYPE, true)), CAPACITY, VOLUME).isErrAnd(ZoneMutationError.OVERLAP::equals));
        assertEquals(List.of(a, b), restore(new ZoneArchive(new Revision(3), List.of(b, a))).snapshot());
        var mutable = new java.util.ArrayList<>(List.of(a));
        var archive = new ZoneArchive(new Revision(1), mutable);
        mutable.clear();
        assertEquals(List.of(a), archive.zones());
        assertThrows(UnsupportedOperationException.class, () -> archive.zones().clear());
    }

    private static byte[] changed(byte[] bytes, int offset, int value) {
        var copy = bytes.clone();
        ByteBuffer.wrap(copy).putInt(offset, value);
        return copy;
    }

    @Test
    void codecRejectsMalformedHeadersPayloadChecksumAndTrailingBytes() throws IOException {
        var archive = new ZoneArchive(new Revision(2), List.of(zone(A, SMALL, 2, 1, 2)));
        var bytes = encode(archive);
        assertEquals(archive, decode(bytes));
        assertEquals(archive, decode(encode(archive)));
        assertThrows(IOException.class, () -> decode(changed(bytes, 0, 0)));
        assertThrows(IOException.class, () -> decode(changed(bytes, HEADER_VERSION, 2)));
        assertThrows(IOException.class, () -> decode(changed(bytes, HEADER_REVISION, -1)));
        assertThrows(IOException.class, () -> decode(changed(bytes, HEADER_COUNT, -1)));
        assertThrows(IOException.class, () -> decode(changed(bytes, HEADER_COUNT, ZoneArchiveCodec.MAX_RECORDS + 1)));
        assertThrows(IOException.class, () -> decode(Arrays.copyOf(bytes, bytes.length - 1)));
        assertThrows(IOException.class, () -> decode(Arrays.copyOf(bytes, bytes.length + 1)));
        var damaged = bytes.clone();
        damaged[damaged.length - 1] ^= 1;
        assertThrows(IOException.class, () -> decode(damaged));
        // Record starts after 20-byte header; UUIDs consume 32 bytes.
        int idStart = HEADER_COUNT + Integer.BYTES + 4 * Long.BYTES + Short.BYTES;
        var badId = bytes.clone();
        badId[idStart] = '!';
        assertThrows(IOException.class, () -> decode(badId));
        int pointStart = idStart + WORLD.toString().length() + Short.BYTES + TYPE.toString().length();
        assertThrows(IOException.class, () -> decode(changed(bytes, pointStart, 1000)));
        int zoneRevision = pointStart + 6 * Integer.BYTES;
        assertThrows(IOException.class, () -> decode(changed(bytes, zoneRevision, -1)));
        assertThrows(IOException.class, () -> encode(new ZoneArchive(new Revision(1),
                Collections.nCopies(ZoneArchiveCodec.MAX_RECORDS + 1, archive.zones().getFirst()))));
        var longId = new NamespacedId("test", "a".repeat(256));
        var longZone = new SpatialZone(A, OWNER, new ZoneDefinition(longId, TYPE, SMALL),
                new Revision(1), new Revision(1), Revision.INITIAL);
        assertThrows(IOException.class, () -> encode(new ZoneArchive(new Revision(1), List.of(longZone))));
        // Construct a length-prefixed oversized identifier directly.
        var raw = new ByteArrayOutputStream();
        var data = new java.io.DataOutputStream(raw);
        data.write(bytes, 0, idStart - Short.BYTES);
        data.writeUTF(longId.toString());
        assertThrows(IOException.class, () -> decode(raw.toByteArray()));
    }

    @Test
    void failedSavePreservesPreviousArchiveAndCleansTemporaryFile() throws IOException {
        var path = directory.resolve("zones.bin");
        var good = new ZoneArchive(new Revision(1), List.of(zone(A, SMALL, 1, 1, 0)));
        ZoneArchiveFile.save(path, good);
        var bad = new ZoneArchive(new Revision(1), Collections.nCopies(ZoneArchiveCodec.MAX_RECORDS + 1,
                good.zones().getFirst()));
        assertThrows(IOException.class, () -> ZoneArchiveFile.save(path, bad));
        assertEquals(good, ZoneArchiveFile.load(path));
        assertThrows(IOException.class, () -> ZoneArchiveFile.load(directory.resolve("missing")));
        try (var files = Files.list(directory)) {
            assertEquals(List.of(path), files.toList());
        }
    }
}
