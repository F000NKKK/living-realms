package io.github.f000nkkk.livingrealms.platform.macos;

import java.io.IOException;
import java.nio.file.Path;

import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;

/** Attempt the actual directory force on the selected filesystem provider. */
public final class MacOsDirectorySync implements DirectorySync {
    @Override
    public Outcome force(Path directory) throws IOException {
        return DirectorySync.forceNio(directory);
    }
}
