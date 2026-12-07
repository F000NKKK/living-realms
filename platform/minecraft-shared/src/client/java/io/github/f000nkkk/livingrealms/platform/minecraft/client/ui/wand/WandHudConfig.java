package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import java.nio.file.Path;
import java.util.Map;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.logging.LogEvent;
import io.github.f000nkkk.livingrealms.foundation.logging.LogLevel;
import io.github.f000nkkk.livingrealms.foundation.logging.Logger;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;
import io.github.f000nkkk.livingrealms.platform.logging.Slf4jLoggerFactory;
import io.github.f000nkkk.livingrealms.platform.ui.UiError;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiHudPreferences;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiHudPreferencesStore;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;

/** Local configuration adapter; never reads from a world save or the network. */
final class WandHudConfig {

    private static final NamespacedId CATEGORY = new NamespacedId(LivingRealmsCore.MOD_ID, "ui/hud_config");
    private static final Logger LOGGER = new Slf4jLoggerFactory().get(CATEGORY);
    private static final String CONFIG_DIRECTORY = "config";
    private static final String FILE_NAME = "livingrealms-hud.properties";
    private static final String ERROR_FIELD = "error";
    private static final String ERROR_TEMPLATE = "HUD configuration operation failed";

    private WandHudConfig() {}

    static UiHudPreferences load(Path gameDirectory) {
        var path = configPath(gameDirectory);
        return UiHudPreferencesStore.load(path).unwrapOrElse(error -> {
            if (error == UiError.CONFIG_MISSING) {
                UiHudPreferencesStore.createDefaults(path).inspectErr(WandHudConfig::report);
            } else {
                report(error);
            }
            return UiHudPreferences.DEFAULT;
        });
    }

    static Result<Unit, UiError> save(Path gameDirectory, UiHudPreferences preferences) {
        return UiHudPreferencesStore.save(configPath(gameDirectory), preferences).inspectErr(WandHudConfig::report);
    }

    private static Path configPath(Path gameDirectory) {
        return gameDirectory.resolve(CONFIG_DIRECTORY).resolve(FILE_NAME);
    }

    private static void report(UiError error) {
        LOGGER.log(LogLevel.WARN, () -> new LogEvent(CATEGORY, ERROR_TEMPLATE,
                Map.of(ERROR_FIELD, error.descriptor().code().value()), none(), none()));
    }
}
