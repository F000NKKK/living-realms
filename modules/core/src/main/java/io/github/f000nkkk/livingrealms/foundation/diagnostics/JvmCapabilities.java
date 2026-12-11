package io.github.f000nkkk.livingrealms.foundation.diagnostics;

import static java.util.Objects.requireNonNull;

/** Cold JVM-visible capability snapshot, not a physical hardware inventory. */
public record JvmCapabilities(String architecture, int availableProcessors,
        long maxHeapBytes, boolean vectorModuleResolved) {

    public JvmCapabilities {
        requireNonNull(architecture);
        if (architecture.isBlank() || availableProcessors < 1 || maxHeapBytes < 1) {
            throw new IllegalArgumentException("Invalid JVM capability snapshot");
        }
    }

    /**
     * Processor count and heap ceiling are process-visible limits.
     * A resolved Vector API module does not prove companion installation,
     * a particular CPU instruction set, or acceleration of production kernels.
     */
    public static JvmCapabilities capture() {
        var runtime = Runtime.getRuntime();
        return new JvmCapabilities(System.getProperty("os.arch", "unknown"),
                runtime.availableProcessors(), runtime.maxMemory(),
                ModuleLayer.boot().findModule("jdk.incubator.vector").isPresent());
    }
}
