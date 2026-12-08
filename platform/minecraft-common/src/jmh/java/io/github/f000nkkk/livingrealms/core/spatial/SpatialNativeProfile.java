package io.github.f000nkkk.livingrealms.core.spatial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** Opt-in Linux-only diagnostic child commands at owner-safe checkpoints. */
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
    private final Path smaps = Path.of("/proc", Long.toString(pid), "smaps_rollup");
    private final Path jcmd = Path.of(System.getProperty("java.home"), "bin", "jcmd");

    SpatialNativeProfile(Path directory) throws IOException {
        if (!Files.isReadable(smaps) || !Files.isExecutable(jcmd)) {
            throw new IOException("Native profile requires Linux smaps_rollup and the current JDK jcmd");
        }
        // Never overwrite an earlier run or write into an arbitrary existing directory.
        this.directory = Files.createDirectory(directory.toAbsolutePath());
    }

    void capture(int cycle, String phase) throws IOException, InterruptedException {
        String prefix = "cycle-" + cycle + "-" + phase;
        Files.copy(smaps, directory.resolve(prefix + ".smaps.txt"));
        if (cycle == 0) {
            command(BASELINE, directory.resolve(prefix + ".baseline.txt"));
        }
        command(SUMMARY, directory.resolve(prefix + ".nmt.txt"));
        if (cycle != 0) {
            command(DIFF, directory.resolve(prefix + ".diff.txt"));
        }
    }

    private void command(String operation, Path report) throws IOException, InterruptedException {
        var process = new ProcessBuilder(jcmd.toString(), Long.toString(pid), NMT, operation)
                .redirectErrorStream(true).redirectOutput(report.toFile()).start();
        try {
            if (!process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new IOException("NMT command timed out: " + operation);
            }
            if (process.exitValue() != 0 || Files.size(report) > MAX_REPORT_BYTES) {
                throw new IOException("NMT command failed or exceeded report limit: " + report);
            }
            boolean accepted;
            try (var lines = Files.lines(report)) {
                accepted = BASELINE.equals(operation)
                        ? lines.anyMatch(line -> line.equals("Baseline taken") || line.equals("Baseline succeeded"))
                        : lines.anyMatch(line -> line.stripLeading().startsWith("Total: reserved="));
            }
            if (!accepted) {
                throw new IOException("NMT command did not produce expected evidence: " + report);
            }
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}
