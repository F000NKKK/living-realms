package io.github.f000nkkk.livingrealms.platform.runtime;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.ProcessMemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Immutable process-start preferences. Loader configuration directory only, never a world or network. */
public record ServerDebugConfig(boolean commands, boolean messages) {
    public static final String FILE_NAME = "livingrealms-debug.properties";
    public static final ServerDebugConfig DEFAULT = new ServerDebugConfig(false, false);

    static final int MAX_BYTES = 4096;
    private static final int CAPACITY = MAX_BYTES + 1;
    private static final MemoryBudget READ_BUDGET = ProcessMemoryBudget.child(CAPACITY);
    private static final String COMMANDS_KEY = "debug.commands";
    private static final String MESSAGES_KEY = "debug.messages";
    private static final String TEMPLATE = """
            # Living Realms server diagnostics, loaded on launch.
            # These switches do not grant command permissions or enable unfinished gameplay.
            debug.commands=false
            debug.messages=false
            """;

    public enum Failure { BUSY, NOT_REGULAR, TOO_LARGE, INVALID, READ_FAILED, CREATE_FAILED }

    /**
     * Read once at loader startup. Preserve any pre-existing file, even if it
     * is invalid. The launcher reports a failure once and uses DEFAULT.
     */
    public static Result<ServerDebugConfig, Failure> loadOrCreate(Path configDirectory) {
        return loadOrCreate(configDirectory, READ_BUDGET, ServerDebugConfig::writeDefaults);
    }

    @FunctionalInterface
    interface DefaultsWriter {
        void write(Path path) throws IOException;
    }

    static Result<ServerDebugConfig, Failure> loadOrCreate(Path configDirectory, MemoryBudget budget,
            DefaultsWriter writer) {
        requireNonNull(writer);
        var path = requireNonNull(configDirectory).resolve(FILE_NAME).toAbsolutePath();
        return requireNonNull(budget).reserve(CAPACITY).<Failure>mapErr(error -> Failure.BUSY)
                .andThen(reservation -> {
                    try {
                        return read(path);
                    } catch (NoSuchFileException missing) {
                        return create(path, writer);
                    } catch (IOException | SecurityException failure) {
                        return err(Failure.READ_FAILED);
                    } finally {
                        reservation.close();
                    }
                });
    }

    private static Result<ServerDebugConfig, Failure> create(Path path, DefaultsWriter writer) {
        try {
            Files.createDirectories(path.getParent());
            try {
                writer.write(path);
            } catch (FileAlreadyExistsException existing) {
                // A concurrent creator may already have published preferences.
                // Re-read once; never overwrite that file or retry a mutation.
                return read(path);
            }
            return ok(DEFAULT);
        } catch (IOException | SecurityException failure) {
            return err(Failure.CREATE_FAILED);
        }
    }

    private static void writeDefaults(Path path) throws IOException {
        Files.writeString(path, TEMPLATE, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }

    private static Result<ServerDebugConfig, Failure> read(Path path) throws IOException {
        var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile()) return err(Failure.NOT_REGULAR);
        var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS);
        try {
            var bytes = input.readNBytes(CAPACITY);
            if (bytes.length > MAX_BYTES) return err(Failure.TOO_LARGE);
            try {
                return parse(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
            } catch (CharacterCodingException invalid) {
                return err(Failure.INVALID);
            }
        } finally {
            input.close();
        }
    }

    /** The generated file uses a deliberately small, unambiguous properties subset. */
    private static Result<ServerDebugConfig, Failure> parse(String text) {
        boolean commands = false;
        boolean messages = false;
        boolean sawCommands = false;
        boolean sawMessages = false;
        for (var raw : text.split("\\R")) {
            var line = raw.strip();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) continue;
            int separator = line.indexOf('=');
            if (separator <= 0) return err(Failure.INVALID);
            String key = line.substring(0, separator).strip();
            String value = line.substring(separator + 1).strip();
            if (!value.equals("true") && !value.equals("false")) return err(Failure.INVALID);
            boolean enabled = value.equals("true");
            switch (key) {
                case COMMANDS_KEY -> {
                    if (sawCommands) return err(Failure.INVALID);
                    sawCommands = true;
                    commands = enabled;
                }
                case MESSAGES_KEY -> {
                    if (sawMessages) return err(Failure.INVALID);
                    sawMessages = true;
                    messages = enabled;
                }
                default -> { return err(Failure.INVALID); }
            }
        }
        return ok(new ServerDebugConfig(commands, messages));
    }
}
