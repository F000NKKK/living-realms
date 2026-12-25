package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.zip.CRC32C;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageCheckpoint.Key;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageCheckpoint.Pending;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageRelocation.Observation;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageRelocation.Plan;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageRelocation.Site;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageRelocation.Stack;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageTransferJournal.Selection;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class ShelterStorageCheckpointTest {
    private static final UUID WORLD = new UUID(0, 1);
    private static final UUID ORDER = new UUID(0, 2);
    private static final NamespacedId DIMENSION = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId BARREL = new NamespacedId("minecraft", "barrel");
    private static final String IDENTITY = "ab".repeat(32);
    private static final DirectorySync SYNC = ignored -> DirectorySync.Outcome.FORCED;
    private final MemoryBudget memory = new MemoryBudget(8L * 1024 * 1024);

    private static Site site(int x) {
        var p = new BlockPoint(x, 64, 0);
        return new Site(BARREL, new Cuboid(p, p), 2);
    }

    private static Key key(int step) {
        return new Key(WORLD, ORDER, Revision.INITIAL, DIMENSION, step, site(0).footprint(),
                new Cuboid(site(0).footprint().min(), site(4).footprint().max()));
    }

    private Pending pending(int step) {
        var stack = new Stack(new NamespacedId("minecraft", "stone"), 3, "ef".repeat(32));
        var origin = new Observation(site(0), List.of(none(), some(stack)));
        var plan = ShelterStorageRelocation.plan(origin, key(step).work(), key(step).territory(),
                site(4), List.of(site(2)), memory).ok().toOptional().orElseThrow();
        var move = plan.checkpointMove(step).toOptional().orElseThrow();
        return new Pending(plan, new Selection(ORDER, Revision.INITIAL, DIMENSION, step, move), IDENTITY);
    }

    @Test
    void bothLegsSurviveWithoutOverwritingOrCrossingWorlds(@TempDir Path directory) throws IOException {
        for (int step : new int[]{0, 1}) {
            var key = key(step);
            var expected = pending(step);
            ShelterStorageCheckpoint.publish(directory, key, expected, memory, SYNC);
            refused(directory, key, expected, SYNC);
            assertEquals(expected, ShelterStorageCheckpoint.load(directory, key, memory));
            var other = new Key(ORDER, ORDER, Revision.INITIAL, DIMENSION, step, key.work(), key.territory());
            rejectRead(directory, other);
            assertEquals(0, memory.reservedBytes());
        }
    }

    private void refused(Path directory, Key key, Pending pending, DirectorySync host) {
        assertThrows(IOException.class, () -> ShelterStorageCheckpoint.publish(directory, key, pending, memory, host));
        assertEquals(0, memory.reservedBytes());
    }

    private void rejectRead(Path directory, Key key) {
        assertThrows(IOException.class, () -> ShelterStorageCheckpoint.load(directory, key, memory));
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void refusesInvalidInputBeforeCreatingAFile(@TempDir Path directory) {
        var p = pending(0);
        var plan = p.plan();
        rejectRead(directory, key(0));
        assertThrows(IOException.class, () -> ShelterStorageCheckpoint.publish(directory, key(0), p,
                new MemoryBudget(0), SYNC));
        refused(directory, key(-1), p, SYNC);
        refused(directory, key(2), p, SYNC);
        refused(directory, key(0), pending(1), SYNC);
        refused(directory, key(0), new Pending(plan, p.selection(), ""), SYNC);
        refused(directory, key(0), new Pending(plan, p.selection(), "G".repeat(64)), SYNC);
        var oversized = new NamespacedId("test", "x".repeat(512));
        refused(directory, new Key(WORLD, ORDER, Revision.INITIAL, oversized, 0, key(0).work(), key(0).territory()),
                p, SYNC);
        for (var buffers : List.of(Collections.nCopies(17, site(2)), List.of(site(2), site(3)), List.of(site(4)))) {
            var altered = new Plan(plan.original(), plan.restored(), buffers, plan.transfers());
            refused(directory, key(0), new Pending(altered, p.selection(), IDENTITY), SYNC);
        }
        assertFalse(Files.exists(key(0).file(directory)));
    }

    @Test
    void retainsEvidenceAfterSyncOrReadbackFailure(@TempDir Path directory) throws IOException {
        refused(directory, key(0), pending(0), ignored -> DirectorySync.Outcome.UNSUPPORTED);
        assertTrue(Files.exists(key(0).file(directory)));
        refused(directory, key(1), pending(1), path -> {
            Files.write(key(1).file(path), new byte[]{1, 2});
            return DirectorySync.Outcome.FORCED;
        });
        assertEquals(2, Files.size(key(1).file(directory)));
    }

    @Test
    void rejectsCorruptAndNoncanonicalBodiesEvenWithUpdatedChecksum(@TempDir Path directory) throws IOException {
        var key = key(0);
        var path = key.file(directory);
        ShelterStorageCheckpoint.publish(directory, key, pending(0), memory, SYNC);
        var valid = Files.readAllBytes(path);
        for (var invalid : List.of(new byte[0], new byte[256 * 1024], Arrays.copyOf(valid, valid.length - 1))) {
            Files.write(path, invalid);
            rejectRead(directory, key);
        }
        // Locate the first site after the journal identity. Each site contains a UTF ID, two points and slot count.
        int source = new String(valid, java.nio.charset.StandardCharsets.ISO_8859_1)
                .indexOf(BARREL.toString()) - Short.BYTES;
        assertTrue(source > 0);
        int siteBytes = Short.BYTES + BARREL.toString().length() + 7 * Integer.BYTES;
        for (int count : new int[]{-1, 17}) {
            var body = valid.clone();
            ByteBuffer.wrap(body).putInt(source + 2 * siteBytes, count);
            rejectRepaired(directory, body);
        }
        var invalidSite = valid.clone();
        ByteBuffer.wrap(invalidSite).putInt(source + siteBytes - Integer.BYTES, 0);
        rejectRepaired(directory, invalidSite);
        var badId = valid.clone();
        badId[source + Short.BYTES] = '!';
        rejectRepaired(directory, badId);
        var longId = Arrays.copyOf(valid, valid.length + 513);
        ByteBuffer.wrap(longId).putShort(source, (short) 513);
        Arrays.fill(longId, source + Short.BYTES, source + Short.BYTES + 513, (byte) 'a');
        rejectRepaired(directory, longId);
        rejectRepaired(directory, Arrays.copyOf(valid, valid.length + 1));
    }

    private void rejectRepaired(Path directory, byte[] bytes) throws IOException {
        var crc = new CRC32C();
        int end = bytes.length - Integer.BYTES;
        crc.update(bytes, 0, end);
        ByteBuffer.wrap(bytes).putInt(end, (int) crc.getValue());
        Files.write(key(0).file(directory), bytes);
        rejectRead(directory, key(0));
    }

    @Test
    void currentStepRequiresSavedPredecessorAndRejectsLateProofs(@TempDir Path directory) throws IOException {
        var first = pending(0);
        var second = pending(1);
        var scope = key(0).scope();
        assertThrows(IOException.class, () -> ShelterStorageCheckpoint.current(directory, scope, memory));
        ShelterStorageCheckpoint.start(directory, key(0), first, memory, SYNC);
        var initial = ShelterStorageCheckpoint.current(directory, scope, memory);
        assertEquals(first, initial.pending());
        assertFalse(initial.physicallySaved());
        assertThrows(IOException.class, () -> ShelterStorageCheckpoint.start(directory, key(0), first, memory, SYNC));
        assertThrows(IOException.class, () -> ShelterStorageCheckpoint.start(directory, key(1), second, memory, SYNC));
        assertThrows(IOException.class, () -> ShelterStorageCheckpoint.recordSave(directory, key(0),
                second, memory, SYNC));
        assertThrows(IOException.class, () -> ShelterStorageCheckpoint.recordSave(directory, key(0),
                new Pending(first.plan(), first.selection(), "changed"), memory, SYNC));
        // The outbound move is identical even though the final destination was substituted.
        var otherPlan = new Plan(first.plan().original(), site(3), first.plan().buffers(), first.plan().transfers());
        assertEquals(first.selection().move(), otherPlan.checkpointMove(0).toOptional().orElseThrow());
        var substituted = new Pending(otherPlan, first.selection(), IDENTITY);
        assertThrows(IOException.class, () -> ShelterStorageCheckpoint.recordSave(directory, key(0),
                substituted, memory, SYNC));
        assertEquals(initial, ShelterStorageCheckpoint.current(directory, scope, memory));
        ShelterStorageCheckpoint.recordSave(directory, key(0), first, memory, SYNC);
        assertTrue(ShelterStorageCheckpoint.current(directory, scope, memory).physicallySaved());
        assertThrows(IOException.class, () -> ShelterStorageCheckpoint.start(directory, key(2), second, memory, SYNC));
        var plan = first.plan();
        var changed = new Plan(plan.original(), site(3), plan.buffers(), plan.transfers());
        var altered = new Pending(changed, second.selection(), IDENTITY);
        assertThrows(IOException.class, () -> ShelterStorageCheckpoint.start(directory, key(1), altered, memory, SYNC));
        assertFalse(Files.exists(key(1).file(directory)));
        ShelterStorageCheckpoint.start(directory, key(1), second, memory, SYNC);
        assertThrows(IOException.class, () -> ShelterStorageCheckpoint.recordSave(directory, key(0),
                first, memory, SYNC));
        var next = ShelterStorageCheckpoint.current(directory, scope, memory);
        assertFalse(next.physicallySaved());
        assertEquals(second, next.pending());
        assertTrue(Files.exists(key(0).file(directory)));
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void cursorIsExclusiveAndDamagedStateNeverFallsBackToAnOlderFile(@TempDir Path directory) throws IOException {
        var scope = key(0).scope();
        var first = pending(0);
        ShelterStorageCheckpoint.start(directory, key(0), first, memory, path -> {
            assertThrows(IOException.class, () -> ShelterStorageCheckpoint.start(path, key(0), first, memory, SYNC));
            return DirectorySync.Outcome.FORCED;
        });
        var cursor = scope.cursor(directory);
        var original = Files.readAllBytes(cursor);
        var changed = original.clone();
        changed[changed.length - 1] ^= 1;
        for (var bytes : List.of(changed, new byte[0])) {
            Files.write(cursor, bytes);
            assertThrows(IOException.class, () -> ShelterStorageCheckpoint.current(directory, scope, memory));
        }
        var wrongVersion = original.clone();
        wrongVersion[Integer.BYTES] ^= 1;
        var crc = new CRC32C();
        int payload = wrongVersion.length - Integer.BYTES;
        crc.update(wrongVersion, 0, payload);
        ByteBuffer.wrap(wrongVersion).putInt(payload, (int) crc.getValue());
        Files.write(cursor, wrongVersion);
        assertThrows(IOException.class, () -> ShelterStorageCheckpoint.current(directory, scope, memory));
        Files.write(cursor, original);
        assertThrows(IOException.class, () -> ShelterStorageCheckpoint.recordSave(directory, key(0),
                first, memory, ignored -> DirectorySync.Outcome.UNSUPPORTED));
        ShelterStorageCheckpoint.recordSave(directory, key(0), first, memory, SYNC);
        assertTrue(ShelterStorageCheckpoint.current(directory, scope, memory).physicallySaved());
        assertThrows(IOException.class, () -> ShelterStorageCheckpoint.recordSave(directory, key(0),
                first, memory, path -> {
                    Files.write(cursor, changed);
                    return DirectorySync.Outcome.FORCED;
                }));
        assertEquals(first, ShelterStorageCheckpoint.load(directory, key(0), memory));
        assertEquals(0, memory.reservedBytes());
    }
}
