package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiHudPreferencesStore;

import io.github.f000nkkk.livingrealms.platform.ui.theme.UiHudPreferences;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Local-only configuration; never reads from a world save or the network. */
final class WandHudConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger(WandHudConfig.class);
    private static final String CONFIG_DIRECTORY = "config";
    private static final String FILE_NAME = "livingrealms-hud.properties";
    private static final String DESCRIPTION = "Living Realms HUD: scale 0.25..1.0; panel opacity 0.0..1.0. Restart client after editing.";

    private WandHudConfig() {}

    static UiHudPreferences load(Path gameDirectory) {
        var path = gameDirectory.resolve(CONFIG_DIRECTORY).resolve(FILE_NAME);
        try {
            return UiHudPreferencesStore.load(path);
        } catch (NoSuchFileException missing) {
            createDefaults(path);
        } catch (IOException | IllegalArgumentException failure) {
            LOGGER.warn("Cannot read Living Realms HUD configuration; using defaults", failure);
        }
        return UiHudPreferences.DEFAULT;
    }

    static boolean save(Path gameDirectory, UiHudPreferences preferences) {
        try {
            UiHudPreferencesStore.save(gameDirectory.resolve(CONFIG_DIRECTORY).resolve(FILE_NAME), preferences);
            return true;
        } catch (IOException failure) {
            LOGGER.warn("Cannot save Living Realms HUD configuration", failure);
            return false;
        }
    }

    private static void createDefaults(Path path) {
        try {
            Files.createDirectories(path.getParent());
            try (var writer = Files.newBufferedWriter(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                UiHudPreferences.DEFAULT.toProperties().store(writer, DESCRIPTION);
            }
        } catch (IOException failure) {
            LOGGER.warn("Cannot create Living Realms HUD configuration; using defaults", failure);
        }
    }
}
