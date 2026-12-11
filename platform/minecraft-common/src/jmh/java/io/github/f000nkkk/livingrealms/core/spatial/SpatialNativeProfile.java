package io.github.f000nkkk.livingrealms.core.spatial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.HostMemoryDiagnostics;
import io.github.f000nkkk.livingrealms.platform.host.HostPlatforms;

/** Opt-in cross-platform diagnostic child commands at owner-safe checkpoints. */
final class SpatialNativeProfile {
    static final String DIRECTORY_PROPERTY = "livingrealms.profile.nativeDirectory";
    private static final String NMT = "VM.native_memory";
    private static final String SUMMARY = "summary";
    private static final String BASELINE = "baseline";
    private static final String DIFF = "summary.diff";
    private static final long COMMAND_TIMEOUT_SECONDS = 30;
    private static final long MAX_REPORT_BYTES = 1024 * 1024;

    private final Path directory;
    private final long pid = ProcessHandle.current().pid();
    private final HostMemoryDiagnostics host;
    private final Path jcmd;

    SpatialNativeProfile(Path directory) throws IOException {
        host = HostPlatforms.current();
        jcmd = Path.of(System.getProperty("java.home"), "bin", host.jcmdExecutable());
        if (!Files.isExecutable(jcmd)) {
            throw new IOException("Native profile requires the current JDK jcmd");
        }
        host.validate(pid);
        // Never overwrite an earlier run or write into an arbitrary existing directory.
        this.directory = Files.createDirectory(directory.toAbsolutePath());
    }

    void capture(int cycle, String phase) throws IOException, InterruptedException {
        String prefix = "cycle-" + cycle + "-" + phase;
        host.captureResident(pid, directory, prefix, this::run);
        if (cycle == 0) {
            command(BASELINE, directory.resolve(prefix + ".baseline.txt"));
        }
        command(SUMMARY, directory.resolve(prefix + ".nmt.txt"));
        if (cycle != 0) {
            command(DIFF, directory.resolve(prefix + ".diff.txt"));
        }
    }

    private void command(String operation, Path report) throws IOException, InterruptedException {
        run(List.of(jcmd.toString(), Long.toString(pid), NMT, operation), report);
        boolean accepted;
        try (var lines = Files.lines(report)) {
            accepted = BASELINE.equals(operation)
                    ? lines.anyMatch(line -> line.equals("Baseline taken") || line.equals("Baseline succeeded"))
                    : lines.anyMatch(line -> line.stripLeading().startsWith("Total: reserved="));
        }
        if (!accepted) {
            throw new IOException("NMT command did not produce expected evidence: " + report);
        }
    }

    private void run(List<String> arguments, Path report) throws IOException, InterruptedException {
        var process = new ProcessBuilder(arguments)
                .redirectErrorStream(true).redirectOutput(report.toFile()).start();
        try {
            if (!process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new IOException("Native diagnostic command timed out: " + report);
            }
            if (process.exitValue() != 0 || Files.size(report) > MAX_REPORT_BYTES) {
                throw new IOException("Native diagnostic command failed or exceeded report limit: " + report);
            }
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}
