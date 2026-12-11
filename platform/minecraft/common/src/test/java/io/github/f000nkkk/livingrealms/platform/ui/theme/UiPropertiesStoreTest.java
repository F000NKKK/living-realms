package io.github.f000nkkk.livingrealms.platform.ui.theme;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinateStep;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class UiPropertiesStoreTest {
    @TempDir Path directory;

    @Test
    void independentlyPersistsTypedSettingsWithoutTouchingHud() throws Exception {
        var hud = directory.resolve("hud.properties");
        var coordinates = directory.resolve("coordinates.properties");
        assertTrue(UiHudPreferencesStore.save(hud, UiHudPreferences.DEFAULT).isOk());
        String original = Files.readString(hud);
        for (var step : WandCoordinateStep.values()) {
            assertTrue(UiPropertiesStore.save(coordinates, step.toProperties(), "Coordinates").isOk());
            assertTrue(UiPropertiesStore.load(coordinates).isOkAnd(p -> WandCoordinateStep.fromProperties(p) == step));
            assertEquals(original, Files.readString(hud));
        }
        assertTrue(UiPropertiesStore.createDefaults(coordinates, WandCoordinateStep.ONE.toProperties(), "Coordinates").isOk());
        assertTrue(UiPropertiesStore.load(coordinates).isOkAnd(p -> WandCoordinateStep.fromProperties(p) == WandCoordinateStep.FOUR_CHUNKS));
        try (var files = Files.list(directory)) {
            assertEquals(2, files.count());
        }
    }

    @Test
    void rawPropertiesRoundTripUnicodeAndArbitraryKeys() {
        var target = directory.resolve("generic.properties");
        var properties = new Properties();
        properties.setProperty("custom.setting", "значение");
        properties.setProperty("custom.other", "42");
        assertTrue(UiPropertiesStore.createDefaults(target, properties, "Generic").isOk());
        assertTrue(UiPropertiesStore.load(target).isOkAnd(properties::equals));
        assertThrows(NullPointerException.class, () -> UiPropertiesStore.createDefaults(target, null, "Generic"));
        assertThrows(NullPointerException.class, () -> UiPropertiesStore.createDefaults(target, properties, null));
        assertThrows(NullPointerException.class, () -> UiPropertiesStore.save(target, properties, null));
    }
}
