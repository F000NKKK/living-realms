package io.github.f000nkkk.livingrealms.platform.host;

import java.io.IOException;
import java.util.Locale;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.HostMemoryDiagnostics;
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
}
