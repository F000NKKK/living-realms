package io.github.f000nkkk.livingrealms.platform.ui.theme;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class UiHudPreferencesStoreTest {
    @TempDir
    Path directory;

    @Test
    void createsAndAtomicallyReplacesConfiguration() throws IOException {
        var path = directory.resolve("config").resolve("hud.properties");
        assertThrows(IOException.class, () -> UiHudPreferencesStore.load(path));
        UiHudPreferencesStore.save(path, UiHudPreferences.DEFAULT);
        assertEquals(UiHudPreferences.DEFAULT, UiHudPreferencesStore.load(path));
        var changed = new UiHudPreferences(0.75f, 0.4f);
        UiHudPreferencesStore.save(path, changed);
        assertEquals(changed, UiHudPreferencesStore.load(path));
        try (var entries = Files.list(path.getParent())) {
            assertEquals(1, entries.count());
        }
    }

    @Test
    void loadHandlesMalformedIndividualValuesAndRejectsBrokenSyntax() throws IOException {
        var path = directory.resolve("hud.properties");
        Files.writeString(path, "hud.scale=0.8\nhud.panelOpacity=wrong\n");
        assertEquals(new UiHudPreferences(0.8f, 0.22f), UiHudPreferencesStore.load(path));
        Files.writeString(path, "hud.scale=\\uNOPE\n");
        assertThrows(IllegalArgumentException.class, () -> UiHudPreferencesStore.load(path));
    }

    @Test
    void failedReplacementLeavesExistingDirectoryAndCleansTemporaryFile() throws IOException {
        var path = Files.createDirectory(directory.resolve("hud.properties"));
        var sentinel = Files.writeString(path.resolve("keep"), "unchanged");
        assertThrows(IOException.class, () -> UiHudPreferencesStore.save(path, UiHudPreferences.DEFAULT));
        assertEquals("unchanged", Files.readString(sentinel));
        assertTrue(Files.isDirectory(path));
        try (var entries = Files.list(directory)) {
            assertEquals(1, entries.count());
        }
    }

    @Test
    void nullInputsAreRejected() {
        assertThrows(NullPointerException.class, () -> UiHudPreferencesStore.load(null));
        assertThrows(NullPointerException.class, () -> UiHudPreferencesStore.save(null, UiHudPreferences.DEFAULT));
        assertThrows(NullPointerException.class, () -> UiHudPreferencesStore.save(directory.resolve("hud"), null));
    }
}
