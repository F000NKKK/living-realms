package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.zip.CRC32C;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenDemographicArchiveTest {
    private static final UUID HOME = new UUID(7, 11), MOTHER = new UUID(19, 23),
            FATHER = new UUID(29, 31), CHILD = new UUID(37, 41), OTHER = new UUID(43, 47);
    private static final CitizenGenetics.Genome GENOME = new CitizenGenetics.Genome(0x0123456789abcdefL);
    private static final CitizenLifeProfile FEMALE = new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, -25L * 365);
    private static final CitizenLifeProfile MALE = new CitizenLifeProfile(CitizenLifeProfile.Sex.MALE, -24L * 365);
    private static final CitizenLineage FOUNDER = new CitizenLineage.Founder();
    private static final int ARENA_BYTES = 65536;
    private static final int HEADER_BYTES = 3 * Integer.BYTES;
    private static final int IDENTITY_BYTES = 4 * Long.BYTES;
    private static final int GENOME_FLAG = HEADER_BYTES + IDENTITY_BYTES + Byte.BYTES;
    private static final int LIFE_FLAG = GENOME_FLAG + Byte.BYTES + Long.BYTES;
    private static final int LINEAGE_FLAG = LIFE_FLAG + Byte.BYTES + Long.BYTES;
    private static final int EVENT_BYTES = 10 * Long.BYTES;

    @TempDir Path directory;

    private static CitizenPosition.State row(UUID id, UUID home) {
        return new CitizenPosition.State(new CitizenPopulation.Identity(id, home), none());
    }

    private static CitizenPosition.State parent(UUID id, CitizenLifeProfile life) {
        return new CitizenPosition.State(new CitizenPopulation.Identity(id, HOME), none(),
                some(GENOME), some(life), some(FOUNDER));
    }

    private static CitizenArchiveFile.Snapshot snapshot(List<CitizenPosition.State> rows, List<CitizenBirthEvent> events, long day) {
        return new CitizenArchiveFile.Snapshot(rows, events, day);
    }

    private static void rewriteChecksum(byte[] bytes) {
        var crc = new CRC32C();
        crc.update(bytes, 0, bytes.length - Integer.BYTES);
        ByteBuffer.wrap(bytes).putInt(bytes.length - Integer.BYTES, (int) crc.getValue());
    }

    @Test
    void fullDemographicArchiveRestoresEveryComponentAcrossBackends() throws IOException {
        var path = directory.resolve("full.lrct");
        var child = new CitizenPosition.State(new CitizenPopulation.Identity(CHILD, HOME), some(new BlockPoint(1, 64, 0)),
                some(new CitizenGenetics.Genome(0)), some(new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 0)),
                some(new CitizenLineage.Parents(MOTHER, FATHER)));
        var rows = List.of(parent(MOTHER, FEMALE), parent(FATHER, MALE), child, row(OTHER, HOME));
        var pending = CitizenBirthEvent.schedule(HOME, MOTHER, FATHER, 9);
        var original = snapshot(rows, List.of(pending), 9);
        CitizenArchiveFile.saveSnapshot(path, original);
        assertEquals(original, CitizenArchiveFile.loadSnapshot(path));
        var catalog = CitizenDemographicStorageTest.completeCatalog();
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(ARENA_BYTES);
            try (var settlements = CitizenDemographicStorageTest.settlements();
                    var restored = CitizenArchiveFile.restore(rows, settlements, budget, backend,
                            ARENA_BYTES, 32, catalog).ok().toOptional().orElseThrow()) {
                assertEquals(rows, new CitizenPosition(restored, catalog).snapshot().ok().toOptional().orElseThrow());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void skillsRoundTripAndLegacyRowsRemainUntrained() throws IOException {
        var path = directory.resolve("skills.lrct");
        var plain = row(MOTHER, HOME);
        var trained = CitizenSkills.EMPTY.gain(CitizenSkills.Trade.BUILDER, 500);
        var resident = new CitizenPosition.State(plain.identity(), plain.position(), plain.genome(),
                some(FEMALE), plain.lineage(), 0, some(trained));
        var empty = new CitizenPosition.State(new CitizenPopulation.Identity(FATHER, HOME), none(), none(),
                some(MALE), none(), 0, some(CitizenSkills.EMPTY));
        var rows = List.of(resident, empty, row(OTHER, HOME));
        CitizenArchiveFile.save(path, rows);
        assertEquals(rows, CitizenArchiveFile.load(path));
        var catalog = CitizenDemographicStorageTest.catalog(CitizenPosition.SCHEMA, CitizenLifeStorage.SCHEMA,
                CitizenSkillStorage.SCHEMA);
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(ARENA_BYTES);
            try (var settlements = CitizenDemographicStorageTest.settlements();
                 var restored = CitizenArchiveFile.restore(rows, settlements, budget, backend,
                         ARENA_BYTES, 32, catalog).ok().toOptional().orElseThrow()) {
                assertEquals(rows, new CitizenPosition(restored, catalog).snapshot().ok().toOptional().orElseThrow());
            }
            assertEquals(0, budget.reservedBytes());
        }
        // Unplaced row: position, genome, life, lineage, then skill flag.
        CitizenArchiveFile.save(path, List.of(plain));
        byte[] current = Files.readAllBytes(path);
        int skillFlag = HEADER_BYTES + IDENTITY_BYTES + 4;
        byte[] legacy = new byte[current.length - 2];
        System.arraycopy(current, 0, legacy, 0, skillFlag);
        System.arraycopy(current, skillFlag + 2, legacy, skillFlag, current.length - skillFlag - 2);
        ByteBuffer.wrap(legacy).putInt(Integer.BYTES, 7);
        rewriteChecksum(legacy);
        Files.write(path, legacy);
        assertEquals(List.of(plain), CitizenArchiveFile.load(path));
        byte[] malformed = current.clone();
        malformed[skillFlag] = 2;
        rewriteChecksum(malformed);
        Files.write(path, malformed);
        assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
        CitizenArchiveFile.save(path, List.of(resident));
        byte[] invalid = Files.readAllBytes(path);
        int packedOffset = skillFlag + Long.BYTES + 1;
        ByteBuffer.wrap(invalid).putLong(packedOffset, -1L);
        rewriteChecksum(invalid);
        Files.write(path, invalid);
        assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
    }

    @Test
    void educationRoundTripAndLegacySkillsRemainWithoutEvidence() throws IOException {
        var path = directory.resolve("education.lrct");
        var plain = row(MOTHER, HOME);
        var trade = CitizenSkills.Trade.FARMER;
        var evidence = CitizenEducation.EMPTY.recordLesson(trade, 5);
        var learned = CitizenSkills.EMPTY.gain(trade, 5);
        var trained = new CitizenPosition.State(plain.identity(), plain.position(), plain.genome(),
                plain.life(), plain.lineage(), 0, some(learned), some(evidence));
        CitizenArchiveFile.save(path, List.of(trained));
        assertEquals(List.of(trained), CitizenArchiveFile.load(path));
        var catalog = CitizenDemographicStorageTest.catalog(CitizenPosition.SCHEMA, CitizenLifeStorage.SCHEMA,
                CitizenSkillStorage.SCHEMA, CitizenEducationStorage.SCHEMA);
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(ARENA_BYTES);
            try (var settlements = CitizenDemographicStorageTest.settlements();
                 var restored = CitizenArchiveFile.restore(List.of(trained), settlements, budget, backend,
                         ARENA_BYTES, 32, catalog).ok().toOptional().orElseThrow()) {
                assertEquals(List.of(trained), new CitizenPosition(restored, catalog).snapshot().ok().toOptional().orElseThrow());
            }
            assertEquals(0, budget.reservedBytes());
        }
        byte[] current = Files.readAllBytes(path);
        int educationFlag = HEADER_BYTES + IDENTITY_BYTES + 4 + 1 + Long.BYTES;
        byte[] legacy = new byte[current.length - 1 - Long.BYTES];
        System.arraycopy(current, 0, legacy, 0, educationFlag);
        System.arraycopy(current, educationFlag + 1 + Long.BYTES, legacy, educationFlag,
                current.length - educationFlag - 1 - Long.BYTES);
        ByteBuffer.wrap(legacy).putInt(Integer.BYTES, 8);
        rewriteChecksum(legacy);
        Files.write(path, legacy);
        assertEquals(List.of(new CitizenPosition.State(plain.identity(), plain.position(), plain.genome(),
                plain.life(), plain.lineage(), 0, some(learned))), CitizenArchiveFile.load(path));
        current[educationFlag] = 2;
        rewriteChecksum(current);
        Files.write(path, current);
        assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
        current[educationFlag] = 1;
        ByteBuffer.wrap(current).putLong(educationFlag + 1, -1L);
        rewriteChecksum(current);
        Files.write(path, current);
        assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
    }

    @Test
    void malformedOptionalFlagsAndDuplicateParentsFailEvenWithValidChecksum() throws IOException {
        var path = directory.resolve("flags.lrct");
        var child = new CitizenPosition.State(new CitizenPopulation.Identity(CHILD, HOME), none(), some(GENOME),
                some(FEMALE), some(new CitizenLineage.Parents(MOTHER, FATHER)));
        CitizenArchiveFile.save(path, List.of(child));
        byte[] valid = Files.readAllBytes(path);
        for (int offset : new int[]{GENOME_FLAG, LIFE_FLAG, LINEAGE_FLAG}) {
            byte[] corrupt = valid.clone();
            corrupt[offset] = 9;
            rewriteChecksum(corrupt);
            Files.write(path, corrupt);
            assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
        }
        byte[] duplicateParents = valid.clone();
        System.arraycopy(duplicateParents, LINEAGE_FLAG + 1, duplicateParents, LINEAGE_FLAG + 1 + 2 * Long.BYTES, 2 * Long.BYTES);
        rewriteChecksum(duplicateParents);
        Files.write(path, duplicateParents);
        assertThrows(IOException.class, () -> CitizenArchiveFile.load(path));
    }

    @Test
    void malformedBirthRecordsAndCountsFailBeforePublication() throws IOException {
        var path = directory.resolve("births.lrct");
        var event = CitizenBirthEvent.schedule(HOME, MOTHER, FATHER, 0);
        var rows = List.of(row(MOTHER, HOME), row(FATHER, HOME));
        CitizenArchiveFile.saveSnapshot(path, snapshot(rows, List.of(event), 0));
        byte[] valid = Files.readAllBytes(path);
        int start = valid.length - Integer.BYTES - EVENT_BYTES;
        for (int count : new int[]{-1, CitizenPopulation.MAX_ADMISSION_ROWS + 1}) {
            byte[] corrupt = valid.clone();
            ByteBuffer.wrap(corrupt).putInt(start - Integer.BYTES, count);
            rewriteChecksum(corrupt);
            Files.write(path, corrupt);
            assertThrows(IOException.class, () -> CitizenArchiveFile.loadSnapshot(path));
        }
        byte[] invalidInterval = valid.clone();
        ByteBuffer.wrap(invalidInterval).putLong(start + 9 * Long.BYTES, 279);
        rewriteChecksum(invalidInterval);
        Files.write(path, invalidInterval);
        assertThrows(IOException.class, () -> CitizenArchiveFile.loadSnapshot(path));
        byte[] noncanonical = valid.clone();
        ByteBuffer.wrap(noncanonical).putLong(start, 0);
        rewriteChecksum(noncanonical);
        Files.write(path, noncanonical);
        assertThrows(IOException.class, () -> CitizenArchiveFile.loadSnapshot(path));
    }

    @Test
    void inconsistentEventsCannotReplacePreviouslyValidArchive() throws IOException {
        var path = directory.resolve("rejected.lrct");
        var event = CitizenBirthEvent.schedule(HOME, MOTHER, FATHER, 0);
        var rows = List.of(row(MOTHER, HOME), row(FATHER, HOME));
        CitizenArchiveFile.saveSnapshot(path, snapshot(rows, List.of(event), 0));
        byte[] valid = Files.readAllBytes(path);
        var noncanonical = new CitizenBirthEvent(CHILD, HOME, MOTHER, FATHER, 0, 280);
        for (var invalid : List.of(
                snapshot(List.of(row(MOTHER, HOME)), List.of(event), 0),
                snapshot(List.of(row(FATHER, HOME)), List.of(event), 0),
                snapshot(List.of(row(MOTHER, OTHER), row(FATHER, HOME)), List.of(event), 0),
                snapshot(List.of(row(MOTHER, HOME), row(FATHER, OTHER)), List.of(event), 0),
                snapshot(List.of(row(MOTHER, HOME), row(FATHER, HOME), row(event.id(), HOME)), List.of(event), 0),
                snapshot(rows, List.of(event, CitizenBirthEvent.schedule(HOME, MOTHER, FATHER, 1)), 1),
                snapshot(rows, List.of(noncanonical), 0),
                snapshot(rows, Collections.nCopies(CitizenBirthQueue.MAX_PENDING + 1, event), 0))) {
            assertThrows(IOException.class, () -> CitizenArchiveFile.saveSnapshot(path, invalid));
            assertArrayEquals(valid, Files.readAllBytes(path));
        }
    }

    @Test
    void eachComponentAllocationFailureRollsBackRestore() {
        var id = new CitizenPopulation.Identity(CHILD, HOME);
        var rows = List.of(
                new CitizenPosition.State(id, none(), some(GENOME), none(), none()),
                new CitizenPosition.State(id, none(), none(), some(FEMALE), none()),
                new CitizenPosition.State(id, none(), none(), none(), some(FOUNDER)));
        var expected = List.of(CitizenArchiveFile.GenomeRejected.class, CitizenArchiveFile.LifeRejected.class,
                CitizenArchiveFile.LineageRejected.class);
        var catalog = CitizenDemographicStorageTest.completeCatalog();
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(80);
            try (var settlements = CitizenDemographicStorageTest.settlements()) {
                for (int index = 0; index < rows.size(); index++) {
                    var failure = CitizenArchiveFile.restore(List.of(rows.get(index)), settlements, budget, backend, 80, 1, catalog)
                            .err().toOptional().orElseThrow();
                    assertEquals(expected.get(index), failure.getClass());
                    assertEquals(0, budget.reservedBytes());
                }
            }
        }
        var budget = new MemoryBudget(ARENA_BYTES);
        try (var settlements = CitizenDemographicStorageTest.settlements()) {
            var selfParent = new CitizenPosition.State(id, none(), none(), none(), some(new CitizenLineage.Parents(CHILD, FATHER)));
            assertTrue(CitizenArchiveFile.restore(List.of(selfParent), settlements, budget, MemoryBackend.HEAP, ARENA_BYTES, 1, catalog)
                    .isErrAnd(error -> error.equals(new CitizenArchiveFile.LineageRejected(CitizenLineageStorage.Admission.SELF_PARENT))));
        }
        assertEquals(0, budget.reservedBytes());
    }
}
