package io.github.f000nkkk.livingrealms.platform.runtime;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class ServerDebugConfigTest {
    @TempDir
    Path root;

    @Test
    void createsDefaultsOnceAndDoesNotRewriteOperatorPreferences() throws IOException {
        var config = root.resolve("config");
        var path = config.resolve(ServerDebugConfig.FILE_NAME);
        assertEquals(ServerDebugConfig.DEFAULT, value(config));
        var template = Files.readString(path);
        assertTrue(template.contains("debug.commands=false"));
        assertTrue(template.contains("debug.messages=false"));
        assertEquals(ServerDebugConfig.DEFAULT, value(config));
        var user = "! Выбрал только сообщения\r\n\r\n debug.messages = true \r\n";
        Files.writeString(path, user);
        assertEquals(new ServerDebugConfig(false, true), value(config));
        assertEquals(user, Files.readString(path));
        Files.writeString(path, "debug.commands=true\ndebug.messages=false\n");
        assertEquals(new ServerDebugConfig(true, false), value(config));
    }

    @Test
    void malformedOrOversizedSettingsDoNotEnableAnythingAndRemainUntouched() throws IOException {
        var path = root.resolve(ServerDebugConfig.FILE_NAME);
        for (var body : new String[] {
                "debug.commands=true\nbad=value", "=true", "debug.messages=yes", "debug.unknown=true",
                "debug.commands=true\ndebug.commands=false", "debug.messages=false\ndebug.messages=true",
                "debug.commands true"
        }) {
            Files.writeString(path, body);
            assertTrue(ServerDebugConfig.loadOrCreate(root).isErrAnd(ServerDebugConfig.Failure.INVALID::equals));
            assertEquals(body, Files.readString(path));
        }
        byte[] invalidUtf8 = {(byte) 0xC3, 0x28};
        Files.write(path, invalidUtf8);
        assertTrue(ServerDebugConfig.loadOrCreate(root).isErrAnd(ServerDebugConfig.Failure.INVALID::equals));
        assertArrayEquals(invalidUtf8, Files.readAllBytes(path));
        Files.writeString(path, "#" + "x".repeat(ServerDebugConfig.MAX_BYTES - 1));
        assertEquals(ServerDebugConfig.DEFAULT, value(root));
        Files.writeString(path, "x", StandardOpenOption.APPEND);
        assertTrue(ServerDebugConfig.loadOrCreate(root).isErrAnd(ServerDebugConfig.Failure.TOO_LARGE::equals));
    }

    @Test
    void refusesNonregularPathAndFailsWhenParentIsNotADirectory() throws IOException {
        Files.createDirectory(root.resolve(ServerDebugConfig.FILE_NAME));
        assertTrue(ServerDebugConfig.loadOrCreate(root).isErrAnd(ServerDebugConfig.Failure.NOT_REGULAR::equals));
        var parentFile = root.resolve("file-config");
        Files.writeString(parentFile, "preserve");
        assertTrue(ServerDebugConfig.loadOrCreate(parentFile).isErrAnd(error ->
                error == ServerDebugConfig.Failure.READ_FAILED || error == ServerDebugConfig.Failure.CREATE_FAILED));
        assertEquals("preserve", Files.readString(parentFile));
        var tooLong = root.resolve("x".repeat(300));
        // File-system providers differ: an overlong component may be classified
        // as a read failure or as a missing path followed by failed creation.
        assertTrue(ServerDebugConfig.loadOrCreate(tooLong).isErrAnd(error ->
                error == ServerDebugConfig.Failure.READ_FAILED || error == ServerDebugConfig.Failure.CREATE_FAILED));
        assertEquals("preserve", Files.readString(parentFile));
    }

    @Test
    void concurrentCreationReadsWinnerAndReleasesReadBudget() throws IOException {
        var budget = new MemoryBudget(ServerDebugConfig.MAX_BYTES + 1L);
        var result = ServerDebugConfig.loadOrCreate(root, budget, path -> {
            Files.writeString(path, "debug.commands=true\ndebug.messages=true\n");
            throw new FileAlreadyExistsException(path.toString());
        });
        assertTrue(result.isOkAnd(new ServerDebugConfig(true, true)::equals));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void failedCreationAndBudgetRefusalNeverPublishOrLeak() {
        var budget = new MemoryBudget(ServerDebugConfig.MAX_BYTES + 1L);
        assertTrue(ServerDebugConfig.loadOrCreate(root, budget, path -> {
            throw new IOException("test create failure");
        }).isErrAnd(ServerDebugConfig.Failure.CREATE_FAILED::equals));
        assertEquals(0, budget.reservedBytes());
        assertTrue(ServerDebugConfig.loadOrCreate(root, new MemoryBudget(ServerDebugConfig.MAX_BYTES),
                path -> fail("no I/O on budget refusal")).isErrAnd(ServerDebugConfig.Failure.BUSY::equals));
        assertFalse(Files.exists(root.resolve(ServerDebugConfig.FILE_NAME)));
    }

    private static ServerDebugConfig value(Path config) {
        return ServerDebugConfig.loadOrCreate(config).ok().toOptional().orElseThrow();
    }
}
