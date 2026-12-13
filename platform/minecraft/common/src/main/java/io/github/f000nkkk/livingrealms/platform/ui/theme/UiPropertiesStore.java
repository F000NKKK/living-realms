package io.github.f000nkkk.livingrealms.platform.ui.theme;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Properties;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.ProcessMemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;
import io.github.f000nkkk.livingrealms.platform.ui.UiError;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** File-backed preferences; JDK exceptions stop at this boundary. */
public final class UiPropertiesStore {

    private static final String TEMP_PREFIX = ".livingrealms-ui-";
    private static final String TEMP_SUFFIX = ".tmp";
    public static final int MAX_CONFIG_BYTES = 16 * 1024;
    private static final int READ_CAPACITY = MAX_CONFIG_BYTES + 1;
    private static final MemoryBudget READ_BUDGET = ProcessMemoryBudget.child(READ_CAPACITY);

    private UiPropertiesStore() {}

    /** Bound even a concurrently growing file, and account for the input buffer through LRMS. */
    public static Result<Properties, UiError> load(Path path) {
        return load(path, READ_BUDGET);
    }

    /** Explicit budget dependency permits shared admission and deterministic capacity tests. */
    static Result<Properties, UiError> load(Path path, MemoryBudget budget) {
        requireNonNull(path);
        return requireNonNull(budget).reserve(READ_CAPACITY).mapErr(error -> UiError.CONFIG_READ_BUSY)
                .andThen(reservation -> {
                    try (var input = new DataInputStream(Files.newInputStream(path))) {
                        byte[] bytes = new byte[READ_CAPACITY];
                        int length = input.readNBytes(bytes, 0, bytes.length);
                        if (length > MAX_CONFIG_BYTES) {
                            return err(UiError.CONFIG_TOO_LARGE);
                        }
                        var properties = new Properties();
                        try (var reader = new InputStreamReader(new ByteArrayInputStream(bytes, 0, length), StandardCharsets.UTF_8)) {
                            properties.load(reader);
                        }
                        return ok(properties);
                    } catch (NoSuchFileException missing) {
                        return err(UiError.CONFIG_MISSING);
                    } catch (IllegalArgumentException invalid) {
                        return err(UiError.CONFIG_INVALID);
                    } catch (IOException | SecurityException failure) {
                        return err(UiError.CONFIG_READ_FAILED);
                    } finally {
                        reservation.close();
                    }
                });
    }

    /** Do not overwrite another process's file while creating defaults. */
    public static Result<Unit, UiError> createDefaults(Path path, Properties defaults, String description) {
        requireNonNull(defaults);
        requireNonNull(description);
        var target = requireNonNull(path).toAbsolutePath();
        try {
            Files.createDirectories(target.getParent());
            try (var writer = Files.newBufferedWriter(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                defaults.store(writer, description);
            } catch (java.nio.file.FileAlreadyExistsException exists) {
                // A concurrent creator is benign only at the target, not in the parent path.
                return Files.isRegularFile(target) ? ok() : err(UiError.CONFIG_WRITE_FAILED);
            }
            return ok();
        } catch (IOException | SecurityException failure) {
            return err(UiError.CONFIG_WRITE_FAILED);
        }
    }

    /** Fail safely if atomic replacement is unsupported; never truncate the live file. */
    public static Result<Unit, UiError> save(Path path, Properties preferences, String description) {
        return save(path, preferences, description, UiPropertiesStore::replaceAtomically);
    }

    @FunctionalInterface
    interface AtomicReplacement {
        void replace(Path temporary, Path target) throws IOException;
    }

    private static void replaceAtomically(Path temporary, Path target) throws IOException {
        Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    /** The replacement dependency is the JDK filesystem boundary, not a fallback to a non-atomic move. */
    static Result<Unit, UiError> save(Path path, Properties preferences, String description, AtomicReplacement replacement) {
        var target = requireNonNull(path).toAbsolutePath();
        requireNonNull(preferences);
        requireNonNull(description);
        requireNonNull(replacement);
        try {
            Files.createDirectories(target.getParent());
            var temporary = Files.createTempFile(target.getParent(), TEMP_PREFIX, TEMP_SUFFIX);
            try {
                try (var writer = Files.newBufferedWriter(temporary)) {
                    preferences.store(writer, description);
                }
                replacement.replace(temporary, target);
                return ok();
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (AtomicMoveNotSupportedException unsupported) {
            return err(UiError.CONFIG_ATOMIC_UNSUPPORTED);
        } catch (IOException | SecurityException failure) {
            return err(UiError.CONFIG_WRITE_FAILED);
        }
    }
}
