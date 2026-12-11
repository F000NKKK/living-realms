package io.github.f000nkkk.livingrealms.foundation.persistence.file;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

import static java.util.Objects.requireNonNull;

/** Trusted local paths. Blocking I/O boundary; never used in ordinary simulation ticks. */
public final class AtomicFile {

    private static final String TEMP_PREFIX = ".livingrealms-";
    private static final String TEMP_SUFFIX = ".tmp";

    @FunctionalInterface
    public interface Writer {
        /** Borrowed stream: do not close or retain it. */
        void write(OutputStream output) throws IOException;
    }

    private AtomicFile() {}

    /**
     * Write and force a sibling temporary file before atomic replacement.
     * No non-atomic fallback. Parent-directory fsync is not portable and is not guaranteed.
     */
    public static void replace(Path path, Writer writer) throws IOException {
        replaceFile(requireNonNull(path).toAbsolutePath(), writer);
    }

    /**
     * Opt-in host-aware replacement. A returned UNSUPPORTED status means the file
     * was already replaced but no directory sync was available. A sync exception
     * also occurs after publication: reconcile the target instead of retrying blindly.
     * A successful force is evidence of the provider operation, not a power-loss guarantee.
     */
    public static DirectorySync.Outcome replaceAndSync(Path path, Writer writer, DirectorySync sync)
            throws IOException {
        var target = requireNonNull(path).toAbsolutePath();
        requireNonNull(sync);
        replaceFile(target, writer);
        return requireNonNull(sync.force(target.getParent()));
    }

    private static void replaceFile(Path target, Writer writer) throws IOException {
        requireNonNull(writer);
        var temporary = Files.createTempFile(target.getParent(), TEMP_PREFIX, TEMP_SUFFIX);
        try {
            try (var channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                var output = Channels.newOutputStream(channel);
                writer.write(output);
                output.flush();
                channel.force(true);
            }
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
