package io.github.f000nkkk.livingrealms.foundation.persistence.file;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class AtomicFileTest {
    @TempDir Path temp;

    @Test
    void publishesBeforeDirectoryForceAndReportsUnsupportedWithoutReplaying() throws IOException {
        var path = temp.resolve("state");
        AtomicFile.replace(path, stream -> stream.write("old".getBytes(StandardCharsets.UTF_8)));
        var result = AtomicFile.replaceAndSync(path,
                stream -> stream.write("new".getBytes(StandardCharsets.UTF_8)), directory -> {
                    assertEquals(temp.toAbsolutePath(), directory);
                    assertEquals("new", Files.readString(path));
                    return DirectorySync.Outcome.UNSUPPORTED;
                });
        assertEquals(DirectorySync.Outcome.UNSUPPORTED, result);
        assertEquals("new", Files.readString(path));
        assertEquals(DirectorySync.Outcome.FORCED, AtomicFile.replaceAndSync(path,
                stream -> stream.write(42), directory -> DirectorySync.Outcome.FORCED));
        assertArrayEquals(new byte[] {42}, Files.readAllBytes(path));
    }

    @Test
    void distinguishesFailureBeforeAndAfterPublication() throws IOException {
        var path = temp.resolve("state");
        Files.writeString(path, "old");
        assertThrows(IOException.class, () -> AtomicFile.replaceAndSync(path,
                stream -> { throw new IOException("writer"); }, directory -> fail("no publication")));
        assertEquals("old", Files.readString(path));
        assertThrows(IOException.class, () -> AtomicFile.replaceAndSync(path,
                stream -> stream.write("new".getBytes(StandardCharsets.UTF_8)),
                directory -> { throw new IOException("directory sync"); }));
        assertEquals("new", Files.readString(path));
        try (var children = Files.list(temp)) {
            assertEquals(1, children.count());
        }
    }
}
