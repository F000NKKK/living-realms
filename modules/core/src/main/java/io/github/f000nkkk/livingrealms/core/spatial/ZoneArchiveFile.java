package io.github.f000nkkk.livingrealms.core.spatial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.AtomicFile;

/** Trusted world path only. Blocking I/O must run outside normal simulation ticks. */
public final class ZoneArchiveFile {

    private ZoneArchiveFile() {}

    public static ZoneArchive load(Path path) throws IOException {
        try (var input = Files.newInputStream(path)) {
            return ZoneArchiveCodec.read(input);
        }
    }

    /** Atomic replacement where supported. No non-atomic fallback or silent empty reload. */
    public static void save(Path path, ZoneArchive archive) throws IOException {
        AtomicFile.replace(path, output -> ZoneArchiveCodec.write(output, archive));
    }
}
