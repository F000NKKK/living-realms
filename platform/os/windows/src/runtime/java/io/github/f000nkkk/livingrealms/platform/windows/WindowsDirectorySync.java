package io.github.f000nkkk.livingrealms.platform.windows;

import java.io.IOException;
import java.nio.file.Path;

import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;

import static java.util.Objects.requireNonNull;

/** Java NIO does not expose a supported Windows directory flush contract. */
public final class WindowsDirectorySync implements DirectorySync {
    @Override
    public Outcome force(Path directory) throws IOException {
        requireNonNull(directory);
        return Outcome.UNSUPPORTED;
    }
}
