package io.github.f000nkkk.livingrealms.platform.host;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import io.github.f000nkkk.livingrealms.platform.linux.LinuxMemoryDiagnostics;
import io.github.f000nkkk.livingrealms.platform.windows.WindowsMemoryDiagnostics;
import io.github.f000nkkk.livingrealms.platform.macos.MacOsMemoryDiagnostics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class HostPlatformsTest {
    @Test
    void selectsExactlyOneImplementationAndRejectsUnsupportedHosts() throws IOException {
        assertInstanceOf(LinuxMemoryDiagnostics.class, HostPlatforms.forName("Linux"));
        assertInstanceOf(WindowsMemoryDiagnostics.class, HostPlatforms.forName("Windows 11"));
        assertInstanceOf(MacOsMemoryDiagnostics.class, HostPlatforms.forName("Mac OS X"));
        assertInstanceOf(MacOsMemoryDiagnostics.class, HostPlatforms.forName("Darwin"));
        assertThrows(IOException.class, () -> HostPlatforms.forName("FreeBSD"));
        assertEquals(HostPlatforms.forName(System.getProperty("os.name")).getClass(),
                HostPlatforms.current().getClass());
    }

    @Test
    void linuxCopiesOnlySelectedProcessEvidence(@TempDir Path temp) throws Exception {
        var linux = new LinuxMemoryDiagnostics(temp);
        assertEquals("jcmd", linux.jcmdExecutable());
        assertThrows(IOException.class, () -> linux.validate(42));
        var proc = Files.createDirectory(temp.resolve("42"));
        var source = proc.resolve("smaps_rollup");
        Files.writeString(source, "Rss: 100 kB\nPss: 90 kB\n");
        linux.validate(42);
        linux.captureResident(42, temp, "phase", (args, report) -> fail("Linux must not spawn commands"));
        assertEquals(Files.readString(source), Files.readString(temp.resolve("phase.smaps.txt")));
        assertThrows(IOException.class, () -> linux.captureResident(42, temp, "phase", (a, b) -> fail()));
    }

    @Test
    void windowsAndMacosUseDistinctEvidenceAndCommands(@TempDir Path temp) throws Exception {
        var windows = new WindowsMemoryDiagnostics();
        windows.validate(42);
        assertEquals("jcmd.exe", windows.jcmdExecutable());
        windows.captureResident(42, temp, "phase", (args, report) -> {
            assertEquals(List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-Command",
                    "(Get-Process -Id 42 -ErrorAction Stop).WorkingSet64"), args);
            assertEquals(temp.resolve("phase.working-set-bytes.txt"), report);
        });
        var mac = new MacOsMemoryDiagnostics();
        mac.validate(42);
        assertEquals("jcmd", mac.jcmdExecutable());
        mac.captureResident(42, temp, "phase", (args, report) -> {
            assertEquals(List.of("/bin/ps", "-o", "rss=", "-p", "42"), args);
            assertEquals(temp.resolve("phase.rss-kib.txt"), report);
        });
        assertThrows(IOException.class, () -> mac.captureResident(42, temp, "phase",
                (args, report) -> { throw new IOException("unavailable"); }));
        assertThrows(InterruptedException.class, () -> windows.captureResident(42, temp, "phase",
                (args, report) -> { throw new InterruptedException(); }));
    }
}
