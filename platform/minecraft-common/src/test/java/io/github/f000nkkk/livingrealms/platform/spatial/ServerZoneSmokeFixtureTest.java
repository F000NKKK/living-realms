package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class ServerZoneSmokeFixtureTest {
    @TempDir Path directory;

    @Test
    void createsRealNonemptyArchiveAndRefusesOverwrite() throws IOException {
        var path = directory.resolve("livingrealms-zones.lrzn");
        ServerZoneSmokeFixture.seed(path);
        ServerZoneSmokeFixture.verify(path);
        assertThrows(IOException.class, () -> ServerZoneSmokeFixture.seed(path));
        assertThrows(AssertionError.class, () -> ServerZoneSmokeFixture.verify(directory.resolve("missing")));
    }
}
