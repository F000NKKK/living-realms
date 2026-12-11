package io.github.f000nkkk.livingrealms.platform.host;

import java.io.IOException;
import java.util.Locale;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.HostMemoryDiagnostics;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import io.github.f000nkkk.livingrealms.platform.linux.LinuxDirectorySync;
import io.github.f000nkkk.livingrealms.platform.windows.WindowsDirectorySync;
import io.github.f000nkkk.livingrealms.platform.macos.MacOsDirectorySync;
import io.github.f000nkkk.livingrealms.platform.linux.LinuxMemoryDiagnostics;
import io.github.f000nkkk.livingrealms.platform.windows.WindowsMemoryDiagnostics;
import io.github.f000nkkk.livingrealms.platform.macos.MacOsMemoryDiagnostics;

import static java.util.Objects.requireNonNull;

/** Host composition boundary. Never used to choose a different Core simulation. */
public final class HostPlatforms {
    private HostPlatforms() {}

    public static HostMemoryDiagnostics current() throws IOException {
        return forName(System.getProperty("os.name"));
    }

    public static HostMemoryDiagnostics forName(String name) throws IOException {
        String os = requireNonNull(name).toLowerCase(Locale.ROOT);
        if (os.startsWith("linux")) return new LinuxMemoryDiagnostics();
        if (os.startsWith("windows")) return new WindowsMemoryDiagnostics();
        if (os.startsWith("mac") || os.startsWith("darwin")) return new MacOsMemoryDiagnostics();
        throw new IOException("Unsupported native profiling host: " + name);
    }

    /** Select a persistence capability at the host composition boundary. */
    public static DirectorySync directorySync() throws IOException {
        return directorySyncForName(System.getProperty("os.name"));
    }

    public static DirectorySync directorySyncForName(String name) throws IOException {
        String os = requireNonNull(name).toLowerCase(Locale.ROOT);
        if (os.startsWith("linux")) return new LinuxDirectorySync();
        if (os.startsWith("windows")) return new WindowsDirectorySync();
        if (os.startsWith("mac") || os.startsWith("darwin")) return new MacOsDirectorySync();
        throw new IOException("Unsupported persistence host: " + name);
    }
}
