package io.github.f000nkkk.livingrealms.platform.linux;

import java.io.IOException;
import java.nio.file.Path;

import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;

/** Attempt the actual directory force on the selected filesystem provider. */
public final class LinuxDirectorySync implements DirectorySync {
    @Override
    public Outcome force(Path directory) throws IOException {
        return DirectorySync.forceNio(directory);
    }
}
