package io.github.f000nkkk.livingrealms.platform.linux;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.HostMemoryDiagnostics;

import static java.util.Objects.requireNonNull;

/** Linux RSS/PSS evidence via the real process's smaps_rollup. */
public final class LinuxMemoryDiagnostics implements HostMemoryDiagnostics {
    private final Path proc;

    public LinuxMemoryDiagnostics() {
        this(Path.of("/proc"));
    }

    /** Explicit proc root for detached diagnostic fixtures. */
    public LinuxMemoryDiagnostics(Path proc) {
        this.proc = requireNonNull(proc);
    }

    private Path smaps(long pid) {
        return proc.resolve(Long.toString(pid)).resolve("smaps_rollup");
    }

    @Override public String jcmdExecutable() { return "jcmd"; }

    @Override
    public void validate(long pid) throws IOException {
        if (!Files.isReadable(smaps(pid))) {
            throw new IOException("Native profile requires readable Linux smaps_rollup");
        }
    }

    @Override
    public void captureResident(long pid, Path directory, String prefix, CommandRunner runner)
            throws IOException {
        Files.copy(smaps(pid), directory.resolve(prefix + ".smaps.txt"));
    }
}
