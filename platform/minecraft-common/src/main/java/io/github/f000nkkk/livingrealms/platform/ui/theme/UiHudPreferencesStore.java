package io.github.f000nkkk.livingrealms.platform.ui.theme;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

import static java.util.Objects.requireNonNull;

/** File-backed preferences, independent of Minecraft. Replace only after a complete write. */
public final class UiHudPreferencesStore {

    private static final String DESCRIPTION = "Living Realms HUD: scale 0.25..1.0; panel opacity 0.0..1.0.";
    private static final String TEMP_PREFIX = ".livingrealms-hud-";
    private static final String TEMP_SUFFIX = ".tmp";

    private UiHudPreferencesStore() {}

    public static UiHudPreferences load(Path path) throws IOException {
        var properties = new Properties();
        try (var reader = Files.newBufferedReader(requireNonNull(path))) {
            properties.load(reader);
        }
        return UiHudPreferences.fromProperties(properties);
    }

    /** Fail safely if the filesystem does not support atomic replacement; never truncate the live file. */
    public static void save(Path path, UiHudPreferences preferences) throws IOException {
        var target = requireNonNull(path).toAbsolutePath();
        requireNonNull(preferences);
        Files.createDirectories(target.getParent());
        var temporary = Files.createTempFile(target.getParent(), TEMP_PREFIX, TEMP_SUFFIX);
        try {
            try (var writer = Files.newBufferedWriter(temporary)) {
                preferences.toProperties().store(writer, DESCRIPTION);
            }
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
