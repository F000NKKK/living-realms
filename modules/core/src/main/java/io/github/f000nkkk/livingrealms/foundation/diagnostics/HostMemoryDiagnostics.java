package io.github.f000nkkk.livingrealms.foundation.diagnostics;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Optional cold host diagnostic capability. Core declares the contract only:
 * no OS detection, platform commands, process launch or host dependencies.
 * Resident metrics are host-specific evidence and must not be equated.
 */
public interface HostMemoryDiagnostics {
    String jcmdExecutable();

    /** Check prerequisites before creating a new diagnostic run directory. */
    void validate(long pid) throws IOException;

    /** Capture the host's resident-memory evidence using a bounded command runner. */
    void captureResident(long pid, Path directory, String prefix, CommandRunner runner)
            throws IOException, InterruptedException;

    @FunctionalInterface
    interface CommandRunner {
        void run(List<String> arguments, Path report) throws IOException, InterruptedException;
    }
}
