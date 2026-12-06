package io.github.f000nkkk.livingrealms.core.spatial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Trusted world path only. Blocking I/O must run outside normal simulation ticks. */
public final class ZoneArchiveFile {

    private static final String TEMP_PREFIX = ".livingrealms-zones-";
    private static final String TEMP_SUFFIX = ".tmp";

    private ZoneArchiveFile() {}

    public static ZoneArchive load(Path path) throws IOException {
        try (var input = Files.newInputStream(path)) {
            return ZoneArchiveCodec.read(input);
        }
    }

    /** Atomic replacement where supported. No non-atomic fallback or silent empty reload. */
    public static void save(Path path, ZoneArchive archive) throws IOException {
        var target = path.toAbsolutePath();
        var temporary = Files.createTempFile(target.getParent(), TEMP_PREFIX, TEMP_SUFFIX);
        try {
            try (var output = Files.newOutputStream(temporary)) {
                ZoneArchiveCodec.write(output, archive);
            }
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
