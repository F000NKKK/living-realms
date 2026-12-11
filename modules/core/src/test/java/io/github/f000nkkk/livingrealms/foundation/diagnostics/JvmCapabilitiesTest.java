package io.github.f000nkkk.livingrealms.foundation.diagnostics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class JvmCapabilitiesTest {
    @Test
    void validatesProcessLimitsWithoutInferringHardware() {
        assertThrows(NullPointerException.class, () -> new JvmCapabilities(null, 1, 1, false));
        assertThrows(IllegalArgumentException.class, () -> new JvmCapabilities(" ", 1, 1, false));
        assertThrows(IllegalArgumentException.class, () -> new JvmCapabilities("aarch64", 0, 1, true));
        assertThrows(IllegalArgumentException.class, () -> new JvmCapabilities("amd64", 1, 0, false));
        var fixture = new JvmCapabilities("aarch64", 1, 1, true);
        assertEquals("aarch64", fixture.architecture());
        assertTrue(fixture.vectorModuleResolved());
    }

    @Test
    void capturesCurrentJvmRatherThanClaimingPhysicalHardware() {
        var profile = JvmCapabilities.capture();
        assertEquals(System.getProperty("os.arch", "unknown"), profile.architecture());
        assertTrue(profile.availableProcessors() > 0);
        assertEquals(Runtime.getRuntime().maxMemory(), profile.maxHeapBytes());
        assertEquals(ModuleLayer.boot().findModule("jdk.incubator.vector").isPresent(),
                profile.vectorModuleResolved());
    }
}
