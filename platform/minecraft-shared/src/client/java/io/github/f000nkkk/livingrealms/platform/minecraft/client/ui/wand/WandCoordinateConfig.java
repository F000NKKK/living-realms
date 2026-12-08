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
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiPropertiesStore;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinateStep;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;

/** Client-only coordinate settings, independent from HUD and world persistence. */
final class WandCoordinateConfig {
    private static final NamespacedId CATEGORY = new NamespacedId(LivingRealmsCore.MOD_ID, "ui/coordinate_config");
    private static final Logger LOGGER = new Slf4jLoggerFactory().get(CATEGORY);
    private static final String FILE_NAME = "livingrealms-coordinates.properties";
    private static final String DESCRIPTION = "Living Realms coordinate movement step: 1, 5, 10, 16, 32, 64.";
    private static final String ERROR_FIELD = "error";
    private static final String ERROR_TEMPLATE = "Coordinate configuration operation failed";

    private WandCoordinateConfig() {}

    static WandCoordinateStep load(Path directory) {
        return UiPropertiesStore.load(path(directory)).map(WandCoordinateStep::fromProperties)
                .unwrapOrElse(error -> {
                    if (error != UiError.CONFIG_MISSING) {
                        report(error);
                    }
                    return WandCoordinateStep.ONE;
                });
    }

    static Result<Unit, UiError> save(Path directory, WandCoordinateStep step) {
        return UiPropertiesStore.save(path(directory), step.toProperties(), DESCRIPTION)
                .inspectErr(WandCoordinateConfig::report);
    }

    private static Path path(Path directory) {
        return directory.resolve("config").resolve(FILE_NAME);
    }

    private static void report(UiError error) {
        LOGGER.log(LogLevel.WARN, () -> new LogEvent(CATEGORY, ERROR_TEMPLATE,
                Map.of(ERROR_FIELD, error.descriptor().code().value()), none(), none()));
    }
}
