package io.github.f000nkkk.livingrealms.platform.host;

import java.io.IOException;
import java.util.Locale;

import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import io.github.f000nkkk.livingrealms.platform.linux.LinuxDirectorySync;
import io.github.f000nkkk.livingrealms.platform.windows.WindowsDirectorySync;
import io.github.f000nkkk.livingrealms.platform.macos.MacOsDirectorySync;

import static java.util.Objects.requireNonNull;

/** Runtime composition only: no process diagnostics or native commands. */
public record RuntimeHost(String name, DirectorySync directorySync) {
    public RuntimeHost {
        requireNonNull(name);
        requireNonNull(directorySync);
    }

    public static RuntimeHost current() throws IOException {
        return forName(System.getProperty("os.name"));
    }

    public static RuntimeHost forName(String name) throws IOException {
        String os = requireNonNull(name).toLowerCase(Locale.ROOT);
        if (os.startsWith("linux")) return new RuntimeHost("Linux", new LinuxDirectorySync());
        if (os.startsWith("windows")) return new RuntimeHost("Windows", new WindowsDirectorySync());
        if (os.startsWith("mac") || os.startsWith("darwin")) return new RuntimeHost("macOS", new MacOsDirectorySync());
        throw new IOException("Unsupported persistence host: " + name);
    }
}
