package io.github.f000nkkk.livingrealms.platform.windows;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.HostMemoryDiagnostics;

/** Windows working set in bytes; PSS is not supplied by this capability. */
public final class WindowsMemoryDiagnostics implements HostMemoryDiagnostics {
    @Override public String jcmdExecutable() { return "jcmd.exe"; }

    @Override public void validate(long pid) { /* Command availability checked at execution. */ }

    @Override
    public void captureResident(long pid, Path directory, String prefix, CommandRunner runner)
            throws IOException, InterruptedException {
        runner.run(List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-Command",
                "(Get-Process -Id " + pid + " -ErrorAction Stop).WorkingSet64"),
                directory.resolve(prefix + ".working-set-bytes.txt"));
    }
}
