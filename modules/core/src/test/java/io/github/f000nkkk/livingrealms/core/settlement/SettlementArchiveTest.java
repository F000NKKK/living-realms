package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneDefinition;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneMutationError;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class SettlementArchiveTest {

    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId TERRITORY = new NamespacedId("livingrealms", "settlement_territory");
    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final UUID FOUNDER = new UUID(0, 3);
    private static final BlockPoint CENTER = new BlockPoint(0, 64, 0);
    private static final Cuboid WORLD_BOUNDS = new Cuboid(new BlockPoint(-224, -64, -224),
            new BlockPoint(223, 319, 223));
    private static final Map<NamespacedId, Cuboid> WORLDS = Map.of(WORLD, WORLD_BOUNDS);
    private static final Cuboid BOUNDS = new Cuboid(new BlockPoint(-16, -64, -16),
            new BlockPoint(16, 319, 16));

    @TempDir
    Path directory;

    private static MemoryBudget budget() {
        return new MemoryBudget(SettlementRegistry.memoryBytes(2));
    }

    private static SettlementArchive archive(Revision revision, List<SpatialZone> zones) {
        return new SettlementArchive(revision, zones.stream().map(zone -> {
            var bounds = zone.definition().bounds();
            return new SettlementArchive.Entry(zone, new BlockPoint(
                    bounds.min().x() + SettlementRegistry.EXISTING_CENTERED_RADIUS, 64,
                    bounds.min().z() + SettlementRegistry.EXISTING_CENTERED_RADIUS));
        }).toList());
    }

    private static SpatialZone entry(UUID id, NamespacedId dimension, NamespacedId type,
            Cuboid bounds, long revision, long content) {
        return new SpatialZone(id, FOUNDER, new ZoneDefinition(dimension, type, bounds),
                new Revision(revision), new Revision(revision), new Revision(content));
    }

    @Test
    void fileRoundTripPreservesIdentityFounderAndRevision() throws IOException {
        var path = directory.resolve("settlements.lrzn");
        var budget = budget();
        SettlementArchive detached;
        SettlementRegistry.Settlement first;
        try (var registry = SettlementArchiveFile.open(path, WORLDS, 2, budget).ok().toOptional().orElseThrow()) {
            assertTrue(registry.archive().entries().isEmpty());
            first = registry.found(FIRST, FOUNDER, WORLD, CENTER).ok().toOptional().orElseThrow();
            detached = registry.archive();
        }
        assertEquals(0, budget.reservedBytes());
        SettlementArchiveFile.save(path, detached);
        try (var registry = SettlementArchiveFile.open(path, WORLDS, 2, budget).ok().toOptional().orElseThrow()) {
            assertEquals(first, registry.at(WORLD, CENTER).toOptional().orElseThrow());
            assertEquals(detached, registry.archive());
            assertEquals(FIRST, registry.founderMembershipAt(FOUNDER, WORLD, CENTER).toOptional().orElseThrow());
            var second = registry.found(SECOND, FOUNDER, WORLD, new BlockPoint(144, 64, 0))
                    .ok().toOptional().orElseThrow();
            assertEquals(new Revision(2), second.revision());
            SettlementArchiveFile.save(path, registry.archive());
        }
        try (var registry = SettlementArchiveFile.open(path, WORLDS, 2, budget).ok().toOptional().orElseThrow()) {
            assertEquals(2, registry.archive().entries().size());
            assertEquals(new Revision(2), registry.archive().revision());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void namedCapitalRoundTripAndVersionOneRefusal() throws IOException {
        var path = directory.resolve("named.lrzn");
        var budget = budget();
        try (var registry = SettlementArchiveFile.open(path, WORLDS, 2, budget).ok().toOptional().orElseThrow()) {
            assertTrue(registry.foundCapital(FIRST, FOUNDER, WORLD, CENTER).isOk());
            var old = registry.archive();
            // Write the original LRST v1 format independently, including its checksum.
            try (var output = Files.newOutputStream(path)) {
                var checksum = new java.util.zip.CRC32C();
                var data = new java.io.DataOutputStream(new java.util.zip.CheckedOutputStream(output, checksum));
                data.writeInt(0x4c525354);
                data.writeInt(1);
                data.writeLong(old.revision().value());
                data.writeInt(1);
                io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRecordCodec.write(data, old.entries().getFirst().zone());
                data.writeInt(CENTER.x());
                data.writeInt(CENTER.y());
                data.writeInt(CENTER.z());
                new java.io.DataOutputStream(output).writeInt((int) checksum.getValue());
            }
            byte[] previous = Files.readAllBytes(path);
            long baseline = budget.reservedBytes();
            assertEquals("Unsupported settlement archive version",
                    assertThrows(IOException.class, () -> SettlementArchiveFile.load(path)).getMessage());
            assertEquals("Unsupported settlement archive version",
                    assertThrows(IOException.class, () -> SettlementArchiveFile.open(path, WORLDS, 2, budget)).getMessage());
            assertArrayEquals(previous, Files.readAllBytes(path));
            assertEquals(baseline, budget.reservedBytes());
            assertEquals(old, registry.archive());
            assertTrue(registry.rename(FOUNDER, FIRST, registry.find(FIRST).map(SettlementRegistry.Settlement::revision).unwrapOr(Revision.INITIAL), SettlementRegistry.NameTarget.SETTLEMENT, "Новый город").isOk());
            assertTrue(registry.rename(FOUNDER, FIRST, registry.find(FIRST).map(SettlementRegistry.Settlement::revision).unwrapOr(Revision.INITIAL), SettlementRegistry.NameTarget.POLITY, "Республика").isOk());
            SettlementArchiveFile.save(path, registry.archive());
        }
        try (var restored = SettlementArchiveFile.open(path, WORLDS, 2, budget).ok().toOptional().orElseThrow()) {
            assertEquals(new SettlementNames("Новый город", "Республика"),
                    restored.namesFor(FOUNDER, FIRST).toOptional().orElseThrow());
            assertEquals(new Revision(3), restored.revision());
            assertEquals(FIRST, restored.markerAt(WORLD, CENTER).toOptional().orElseThrow().id());
            assertEquals("Новый город", restored.polityMembers(FOUNDER, FIRST).getFirst().name());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void malformedNamesAreRejectedByArchiveAndRegistryWithoutPublication() throws IOException {
        var path = directory.resolve("invalid-names.lrzn");
        var budget = budget();
        var capitalType = new NamespacedId("livingrealms", "capital_territory");
        var dependentType = new NamespacedId("livingrealms", "dependent_territory");
        var capital = entry(FIRST, WORLD, capitalType, BOUNDS, 1, 0);
        var invalid = new SettlementNames("Invalid\nName", "");
        var bad = new SettlementArchive(new Revision(1), List.of(new SettlementArchive.Entry(capital, CENTER, invalid)));
        assertTrue(SettlementRegistry.restore(bad, WORLDS, 2, budget).isErrAnd(ZoneMutationError.FORBIDDEN::equals));
        var diagnostic = entry(FIRST, WORLD, TERRITORY, BOUNDS, 1, 0);
        var dependent = entry(FIRST, WORLD, dependentType, BOUNDS, 1, 0);
        for (var misplaced : List.of(
                new SettlementArchive.Entry(diagnostic, CENTER, new SettlementNames("Town", "")),
                new SettlementArchive.Entry(dependent, CENTER, new SettlementNames("", "State")))) {
            assertTrue(SettlementRegistry.restore(new SettlementArchive(new Revision(1), List.of(misplaced)),
                    WORLDS, 2, budget).isErrAnd(ZoneMutationError.FORBIDDEN::equals));
        }
        var mismatched = new SettlementArchive(new Revision(1), List.of(
                new SettlementArchive.Entry(capital, CENTER, new SettlementNames("Town", ""))));
        assertTrue(SettlementRegistry.restore(mismatched, WORLDS, 2, budget)
                .isErrAnd(ZoneMutationError.INVALID_REVISION::equals));
        assertEquals(0, budget.peakBytes());
        var valid = new SettlementArchive(new Revision(1), List.of(new SettlementArchive.Entry(capital, CENTER)));
        SettlementArchiveFile.save(path, valid);
        var original = Files.readAllBytes(path);
        assertThrows(IOException.class, () -> SettlementArchiveFile.save(path, bad));
        assertArrayEquals(original, Files.readAllBytes(path));
        // Independent, checksummed v2 record containing an invalid name.
        try (var output = Files.newOutputStream(path)) {
            var checksum = new java.util.zip.CRC32C();
            var data = new java.io.DataOutputStream(new java.util.zip.CheckedOutputStream(output, checksum));
            data.writeInt(0x4c525354);
            data.writeInt(2);
            data.writeLong(1);
            data.writeInt(1);
            io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRecordCodec.write(data, capital);
            data.writeInt(CENTER.x());
            data.writeInt(CENTER.y());
            data.writeInt(CENTER.z());
            data.writeUTF(invalid.settlement());
            data.writeUTF(invalid.polity());
            new java.io.DataOutputStream(output).writeInt((int) checksum.getValue());
        }
        var corrupted = Files.readAllBytes(path);
        assertThrows(IOException.class, () -> SettlementArchiveFile.open(path, WORLDS, 2, budget));
        assertArrayEquals(corrupted, Files.readAllBytes(path));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void encodedNameLimitRejectsOversizeBeforeReadingPayloadAndAllowsMaximum() throws IOException {
        var path = directory.resolve("encoded-name.lrzn");
        var budget = budget();
        String maximum = "界".repeat(SettlementNames.MAX_LENGTH);
        try (var registry = SettlementArchiveFile.open(path, WORLDS, 2, budget).ok().toOptional().orElseThrow()) {
            var capital = registry.foundCapital(FIRST, FOUNDER, WORLD, CENTER).ok().toOptional().orElseThrow();
            assertTrue(registry.rename(FOUNDER, FIRST, capital.revision(), SettlementRegistry.NameTarget.SETTLEMENT,
                    maximum).isOk());
            SettlementArchiveFile.save(path, registry.archive());
            assertEquals(registry.archive(), SettlementArchiveFile.load(path));
        }
        var bytes = Files.readAllBytes(path);
        // Last record: UTF length + maximum name bytes + empty state name length + CRC.
        int prefix = bytes.length - Integer.BYTES - Short.BYTES - 3 * SettlementNames.MAX_LENGTH - Short.BYTES;
        for (int length : new int[]{3 * SettlementNames.MAX_LENGTH + 1, 65535}) {
            var malformed = bytes.clone();
            java.nio.ByteBuffer.wrap(malformed).putShort(prefix, (short) length);
            Files.write(path, malformed);
            var failure = assertThrows(IOException.class, () -> SettlementArchiveFile.load(path));
            assertEquals("Settlement display name exceeds encoded byte limit", failure.getMessage());
            assertArrayEquals(malformed, Files.readAllBytes(path));
        }
        Files.write(path, java.util.Arrays.copyOf(bytes, prefix + Short.BYTES + 1));
        assertThrows(java.io.EOFException.class, () -> SettlementArchiveFile.load(path));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void exhaustedRevisionRefusesRenameWithoutPublishing() {
        var budget = budget();
        var capitalType = new NamespacedId("livingrealms", "capital_territory");
        var zone = entry(FIRST, WORLD, capitalType, BOUNDS, Long.MAX_VALUE, 0);
        var archive = new SettlementArchive(new Revision(Long.MAX_VALUE),
                List.of(new SettlementArchive.Entry(zone, CENTER)));
        try (var registry = SettlementRegistry.restore(archive, WORLDS, 2, budget).ok().toOptional().orElseThrow()) {
            assertTrue(registry.rename(FOUNDER, FIRST, registry.find(FIRST).map(SettlementRegistry.Settlement::revision).unwrapOr(Revision.INITIAL), SettlementRegistry.NameTarget.SETTLEMENT, "Town")
                    .isErrAnd(SettlementRegistry.NameFailure.REVISION_EXHAUSTED::equals));
            assertEquals(archive, registry.archive());
            assertEquals(SettlementNames.EMPTY, registry.namesFor(FOUNDER, FIRST).toOptional().orElseThrow());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void malformedOrForeignTerritoriesNeverAllocateAnIndex() {
        var budget = budget();
        var unknown = new NamespacedId("test", "unknown");
        assertRejected(entry(FIRST, WORLD, unknown, BOUNDS, 1, 0), ZoneMutationError.UNKNOWN_TYPE, budget);
        assertRejected(entry(FIRST, unknown, TERRITORY, BOUNDS, 1, 0), ZoneMutationError.UNKNOWN_DIMENSION, budget);
        for (var bounds : List.of(
                new Cuboid(BOUNDS.min(), new BlockPoint(15, 319, 16)),
                new Cuboid(BOUNDS.min(), new BlockPoint(17, 319, 16)),
                new Cuboid(BOUNDS.min(), new BlockPoint(16, 319, 15)),
                new Cuboid(BOUNDS.min(), new BlockPoint(16, 319, 17)),
                new Cuboid(new BlockPoint(-16, -63, -16), BOUNDS.max()),
                new Cuboid(BOUNDS.min(), new BlockPoint(16, 318, 16)))) {
            assertRejected(entry(FIRST, WORLD, TERRITORY, bounds, 1, 0), ZoneMutationError.OUT_OF_BOUNDS, budget);
        }
        assertRejected(entry(FIRST, WORLD, TERRITORY, BOUNDS, 2, 1), ZoneMutationError.INVALID_REVISION, budget);
        assertEquals(0, budget.peakBytes());
        assertEquals(0, budget.reservedBytes());
        assertThrows(NullPointerException.class, () -> SettlementRegistry.restore(null, WORLDS, 2, budget));
        assertThrows(NullPointerException.class, () -> SettlementRegistry.restore(
                archive(Revision.INITIAL, List.of()), WORLDS, 2, null));
    }

    private static void assertRejected(SpatialZone zone, ZoneMutationError error, MemoryBudget budget) {
        assertTrue(SettlementRegistry.restore(archive(new Revision(2), List.of(zone)), WORLDS, 2, budget)
                .isErrAnd(error::equals));
    }

    @Test
    void restoredFootprintRequiresEveryExactBoundaryAndAnAnchorInsideTheTerritory() {
        var budget = budget();
        var anchor = new BlockPoint(-1, 64, -1);
        var min = new BlockPoint(-80, -64, -80);
        var max = new BlockPoint(63, 319, 63);
        var chunk = new Cuboid(min, max);
        for (var bounds : List.of(
                new Cuboid(new BlockPoint(-79, -64, -80), max),
                new Cuboid(min, new BlockPoint(62, 319, 63)),
                new Cuboid(new BlockPoint(-80, -64, -79), max),
                new Cuboid(min, new BlockPoint(63, 319, 62)),
                new Cuboid(new BlockPoint(-80, -63, -80), max),
                new Cuboid(min, new BlockPoint(63, 318, 63)))) {
            var zone = entry(FIRST, WORLD, TERRITORY, bounds, 1, 0);
            var malformed = new SettlementArchive(new Revision(1), List.of(new SettlementArchive.Entry(zone, anchor)));
            assertTrue(SettlementRegistry.restore(malformed, WORLDS, 2, budget)
                    .isErrAnd(ZoneMutationError.OUT_OF_BOUNDS::equals));
        }
        var zone = entry(FIRST, WORLD, TERRITORY, chunk, 1, 0);
        var outside = new SettlementArchive(new Revision(1),
                List.of(new SettlementArchive.Entry(zone, new BlockPoint(64, 64, -1))));
        assertTrue(SettlementRegistry.restore(outside, WORLDS, 2, budget)
                .isErrAnd(ZoneMutationError.OUT_OF_BOUNDS::equals));
        assertEquals(0, budget.peakBytes());
        var valid = new SettlementArchive(new Revision(1), List.of(new SettlementArchive.Entry(zone, anchor)));
        try (var registry = SettlementRegistry.restore(valid, WORLDS, 2, budget).ok().toOptional().orElseThrow()) {
            assertEquals(valid, registry.archive());
            assertEquals(chunk, registry.foundingBounds(WORLD, anchor).ok().toOptional().orElseThrow());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void restoreReusesSpatialValidationAndReleasesStagedIndex() {
        var budget = budget();
        var first = entry(FIRST, WORLD, TERRITORY, BOUNDS, 1, 0);
        var second = entry(SECOND, WORLD, TERRITORY, BOUNDS, 2, 0);
        var overlapping = archive(new Revision(2), List.of(first, second));
        assertTrue(SettlementRegistry.restore(overlapping, WORLDS, 1, budget)
                .isErrAnd(ZoneMutationError.CAPACITY_EXCEEDED::equals));
        assertTrue(SettlementRegistry.restore(overlapping, WORLDS, 2, budget)
                .isErrAnd(ZoneMutationError.OVERLAP::equals));
        var duplicate = archive(new Revision(2), List.of(first, first));
        assertTrue(SettlementRegistry.restore(duplicate, WORLDS, 2, budget)
                .isErrAnd(ZoneMutationError.DUPLICATE_ID::equals));
        assertEquals(0, budget.reservedBytes());
        var denied = new MemoryBudget(0);
        assertTrue(SettlementRegistry.restore(archive(new Revision(1), List.of(first)), WORLDS, 2, denied)
                .isErr());
        assertEquals(0, denied.reservedBytes());
    }

    @Test
    void corruptedFileRefusesWithoutResetAndForeignArchiveIsRejected() throws IOException {
        var path = directory.resolve("settlements.lrzn");
        var budget = budget();
        var first = entry(FIRST, WORLD, TERRITORY, BOUNDS, 1, 0);
        SettlementArchiveFile.save(path, archive(new Revision(1), List.of(first)));
        var bytes = Files.readAllBytes(path);
        bytes[bytes.length - 1] ^= 1;
        Files.write(path, bytes);
        assertThrows(IOException.class, () -> SettlementArchiveFile.open(path, WORLDS, 2, budget));
        assertArrayEquals(bytes, Files.readAllBytes(path));
        assertEquals(0, budget.reservedBytes());
        var foreign = entry(FIRST, WORLD, new NamespacedId("test", "road"), BOUNDS, 1, 0);
        SettlementArchiveFile.save(path, archive(new Revision(1), List.of(foreign)));
        assertTrue(SettlementArchiveFile.open(path, WORLDS, 2, budget).isErrAnd(ZoneMutationError.UNKNOWN_TYPE::equals));
        assertThrows(NullPointerException.class, () -> SettlementArchiveFile.open(null, WORLDS, 2, budget));
        assertThrows(NullPointerException.class, () -> SettlementArchiveFile.save(null, archive(
                Revision.INITIAL, List.of())));
        assertThrows(NullPointerException.class, () -> SettlementArchiveFile.save(path, null));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void exactAnchorAndArchiveEnvelopeAreValidated() throws IOException {
        var budget = budget();
        var zone = entry(FIRST, WORLD, TERRITORY, BOUNDS, 1, 0);
        for (var point : List.of(new BlockPoint(0, 320, 0), new BlockPoint(1, 64, 0),
                new BlockPoint(0, 64, 1))) {
            var invalid = new SettlementArchive(new Revision(1), List.of(new SettlementArchive.Entry(zone, point)));
            assertTrue(SettlementRegistry.restore(invalid, WORLDS, 2, budget)
                    .isErrAnd(ZoneMutationError.OUT_OF_BOUNDS::equals));
        }
        assertEquals(0, budget.peakBytes());
        assertThrows(NullPointerException.class, () -> new SettlementArchive(null, List.of()));
        assertThrows(NullPointerException.class, () -> new SettlementArchive(Revision.INITIAL, null));
        assertThrows(NullPointerException.class, () -> new SettlementArchive.Entry(null, CENTER));
        assertThrows(NullPointerException.class, () -> new SettlementArchive.Entry(zone, null));
        var path = directory.resolve("settlements.lrzn");
        var valid = archive(new Revision(1), List.of(zone));
        SettlementArchiveFile.save(path, valid);
        assertEquals(valid, SettlementArchiveFile.load(path));
        var bytes = Files.readAllBytes(path);
        for (int offset : new int[]{0, 4, 8, 16}) {
            var invalid = bytes.clone();
            java.nio.ByteBuffer.wrap(invalid).putInt(offset, -1);
            Files.write(path, invalid);
            assertThrows(IOException.class, () -> SettlementArchiveFile.load(path));
            assertArrayEquals(invalid, Files.readAllBytes(path));
        }
        var tooMany = bytes.clone();
        java.nio.ByteBuffer.wrap(tooMany).putInt(16,
                io.github.f000nkkk.livingrealms.core.spatial.ZoneArchiveCodec.MAX_RECORDS + 1);
        Files.write(path, tooMany);
        assertThrows(IOException.class, () -> SettlementArchiveFile.load(path));
        Files.write(path, java.util.Arrays.copyOf(bytes, bytes.length + 1));
        assertThrows(IOException.class, () -> SettlementArchiveFile.load(path));
        Files.write(path, java.util.Arrays.copyOf(bytes, bytes.length - 1));
        assertThrows(IOException.class, () -> SettlementArchiveFile.load(path));
        Files.write(path, bytes);
        assertThrows(IOException.class, () -> SettlementArchiveFile.save(path,
                new SettlementArchive(new Revision(1), java.util.Collections.nCopies(
                        io.github.f000nkkk.livingrealms.core.spatial.ZoneArchiveCodec.MAX_RECORDS + 1,
                        valid.entries().getFirst()))));
        assertArrayEquals(bytes, Files.readAllBytes(path));
        io.github.f000nkkk.livingrealms.core.spatial.ZoneArchiveFile.save(path,
                new io.github.f000nkkk.livingrealms.core.spatial.ZoneArchive(new Revision(1), List.of(zone)));
        var obsolete = Files.readAllBytes(path);
        assertThrows(IOException.class, () -> SettlementArchiveFile.open(path, WORLDS, 2, budget));
        assertArrayEquals(obsolete, Files.readAllBytes(path));
        assertEquals(0, budget.reservedBytes());
    }
}
