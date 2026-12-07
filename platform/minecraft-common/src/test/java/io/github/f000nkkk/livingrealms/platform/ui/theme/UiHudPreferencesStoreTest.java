package io.github.f000nkkk.livingrealms.platform.ui.theme;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import io.github.f000nkkk.livingrealms.platform.ui.UiError;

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
        assertTrue(UiHudPreferencesStore.load(path).isErrAnd(error -> error == UiError.CONFIG_MISSING));
        assertTrue(UiHudPreferencesStore.save(path, UiHudPreferences.DEFAULT).isOk());
        assertTrue(UiHudPreferencesStore.load(path).isOkAnd(UiHudPreferences.DEFAULT::equals));
        var changed = new UiHudPreferences(0.75f, 0.4f);
        assertTrue(UiHudPreferencesStore.save(path, changed).isOk());
        assertTrue(UiHudPreferencesStore.load(path).isOkAnd(changed::equals));
        try (var entries = Files.list(path.getParent())) {
            assertEquals(1, entries.count());
        }
    }

    @Test
    void loadHandlesMalformedIndividualValuesAndRejectsBrokenSyntax() throws IOException {
        var path = directory.resolve("hud.properties");
        Files.writeString(path, "hud.scale=0.8\nhud.panelOpacity=wrong\n");
        assertTrue(UiHudPreferencesStore.load(path).isOkAnd(new UiHudPreferences(0.8f, 0.22f)::equals));
        Files.writeString(path, "hud.scale=\\uNOPE\n");
        assertTrue(UiHudPreferencesStore.load(path).isErrAnd(error -> error == UiError.CONFIG_INVALID));
    }

    @Test
    void failedReplacementLeavesExistingDirectoryAndCleansTemporaryFile() throws IOException {
        var path = Files.createDirectory(directory.resolve("hud.properties"));
        var sentinel = Files.writeString(path.resolve("keep"), "unchanged");
        assertTrue(UiHudPreferencesStore.save(path, UiHudPreferences.DEFAULT).isErrAnd(error -> error == UiError.CONFIG_WRITE_FAILED));
        assertEquals("unchanged", Files.readString(sentinel));
        assertTrue(Files.isDirectory(path));
        try (var entries = Files.list(directory)) {
            assertEquals(1, entries.count());
        }
    }

    @Test
    void boundsInputAndReleasesReadReservationOnFailure() throws IOException {
        var path = directory.resolve("hud.properties");
        Files.writeString(path, "#".repeat(UiHudPreferencesStore.MAX_CONFIG_BYTES + 1));
        assertTrue(UiHudPreferencesStore.load(path).isErrAnd(error -> error == UiError.CONFIG_TOO_LARGE));
        Files.writeString(path, "#".repeat(UiHudPreferencesStore.MAX_CONFIG_BYTES));
        assertTrue(UiHudPreferencesStore.load(path).isOkAnd(UiHudPreferences.DEFAULT::equals));
        assertTrue(UiHudPreferencesStore.load(directory).isErrAnd(error -> error == UiError.CONFIG_READ_FAILED));
        assertTrue(UiHudPreferencesStore.load(path).isOk());
    }

    @Test
    void defaultCreationDoesNotOverwriteExistingSettings() throws IOException {
        var path = directory.resolve("config").resolve("hud.properties");
        assertTrue(UiHudPreferencesStore.createDefaults(path).isOk());
        assertTrue(UiHudPreferencesStore.load(path).isOkAnd(UiHudPreferences.DEFAULT::equals));
        var changed = new UiHudPreferences(0.8f, 0.4f);
        assertTrue(UiHudPreferencesStore.save(path, changed).isOk());
        assertTrue(UiHudPreferencesStore.createDefaults(path).isOk());
        assertTrue(UiHudPreferencesStore.load(path).isOkAnd(changed::equals));
        var blocker = Files.writeString(directory.resolve("blocker"), "file");
        assertTrue(UiHudPreferencesStore.createDefaults(blocker.resolve("hud")).isErrAnd(
                error -> error == UiError.CONFIG_WRITE_FAILED));
    }

    @Test
    void nullInputsAreRejected() {
        assertThrows(NullPointerException.class, () -> UiHudPreferencesStore.load(null));
        assertThrows(NullPointerException.class, () -> UiHudPreferencesStore.save(null, UiHudPreferences.DEFAULT));
        assertThrows(NullPointerException.class, () -> UiHudPreferencesStore.save(directory.resolve("hud"), null));
    }
}
