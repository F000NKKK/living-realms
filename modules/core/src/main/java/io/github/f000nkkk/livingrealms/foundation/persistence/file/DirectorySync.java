package io.github.f000nkkk.livingrealms.foundation.persistence.file;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import static java.util.Objects.requireNonNull;

/** Cold persistence port: no OS detection and no implicit durability guarantee. */
@FunctionalInterface
public interface DirectorySync {
    enum Outcome { FORCED, UNSUPPORTED }

    /**
     * Force directory metadata through the selected provider, or explicitly
     * report an unsupported capability. IOException is a failed or uncertain
     * operation, not a reason to silently downgrade the guarantee.
     */
    Outcome force(Path directory) throws IOException;

    /** Shared portable NIO operation selected by a host adapter, not a host policy. */
    static Outcome forceNio(Path directory) throws IOException {
        requireNonNull(directory);
        try (var channel = FileChannel.open(directory, StandardOpenOption.READ)) {
            channel.force(true);
            return Outcome.FORCED;
        }
    }
}
