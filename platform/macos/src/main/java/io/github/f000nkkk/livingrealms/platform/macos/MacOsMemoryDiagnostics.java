package io.github.f000nkkk.livingrealms.platform.macos;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.HostMemoryDiagnostics;

/** macOS RSS in KiB; PSS is not supplied by this capability. */
public final class MacOsMemoryDiagnostics implements HostMemoryDiagnostics {
    @Override public String jcmdExecutable() { return "jcmd"; }

    @Override public void validate(long pid) { /* Command availability checked at execution. */ }

    @Override
    public void captureResident(long pid, Path directory, String prefix, CommandRunner runner)
            throws IOException, InterruptedException {
        runner.run(List.of("/bin/ps", "-o", "rss=", "-p", Long.toString(pid)),
                directory.resolve(prefix + ".rss-kib.txt"));
    }
}
