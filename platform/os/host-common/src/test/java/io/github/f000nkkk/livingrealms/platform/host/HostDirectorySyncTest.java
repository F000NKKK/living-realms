package io.github.f000nkkk.livingrealms.platform.host;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import io.github.f000nkkk.livingrealms.foundation.persistence.file.AtomicFile;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import io.github.f000nkkk.livingrealms.platform.linux.LinuxDirectorySync;
import io.github.f000nkkk.livingrealms.platform.windows.WindowsDirectorySync;
import io.github.f000nkkk.livingrealms.platform.macos.MacOsDirectorySync;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class HostDirectorySyncTest {
    @Test
    void selectsExplicitHostPolicy(@TempDir Path temp) throws IOException {
        assertInstanceOf(LinuxDirectorySync.class, HostPlatforms.directorySyncForName("Linux"));
        assertInstanceOf(WindowsDirectorySync.class, HostPlatforms.directorySyncForName("Windows 11"));
        assertInstanceOf(MacOsDirectorySync.class, HostPlatforms.directorySyncForName("Mac OS X"));
        assertInstanceOf(MacOsDirectorySync.class, HostPlatforms.directorySyncForName("Darwin"));
        assertThrows(IOException.class, () -> HostPlatforms.directorySyncForName("Unknown"));
        assertEquals(DirectorySync.Outcome.UNSUPPORTED, new WindowsDirectorySync().force(temp));
    }

    @Test
    void exercisesRealHostAtomicReplacementAndDirectoryPolicy(@TempDir Path temp) throws IOException {
        var sync = HostPlatforms.directorySync();
        var target = temp.resolve("state");
        var result = AtomicFile.replaceAndSync(target, stream -> stream.write(17), sync);
        assertArrayEquals(new byte[] {17}, Files.readAllBytes(target));
        if (sync instanceof WindowsDirectorySync) {
            assertEquals(DirectorySync.Outcome.UNSUPPORTED, result);
        } else {
            assertEquals(DirectorySync.Outcome.FORCED, result);
            assertThrows(IOException.class, () -> sync.force(temp.resolve("missing")));
        }
    }
}
