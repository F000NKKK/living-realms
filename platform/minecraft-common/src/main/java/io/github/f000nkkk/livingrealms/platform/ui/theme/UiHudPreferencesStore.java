package io.github.f000nkkk.livingrealms.platform.ui.theme;

import java.nio.file.Path;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;
import io.github.f000nkkk.livingrealms.platform.ui.UiError;

import static java.util.Objects.requireNonNull;

/** Typed HUD adapter over the shared bounded, atomic client properties store. */
public final class UiHudPreferencesStore {
    private static final String DESCRIPTION = "Living Realms HUD: scale 0.25..1.0; panel opacity 0.0..1.0.";
    public static final int MAX_CONFIG_BYTES = UiPropertiesStore.MAX_CONFIG_BYTES;

    private UiHudPreferencesStore() {}

    public static Result<UiHudPreferences, UiError> load(Path path) {
        return UiPropertiesStore.load(path).map(UiHudPreferences::fromProperties);
    }

    static Result<UiHudPreferences, UiError> load(Path path, MemoryBudget budget) {
        return UiPropertiesStore.load(path, budget).map(UiHudPreferences::fromProperties);
    }

    public static Result<Unit, UiError> createDefaults(Path path) {
        return UiPropertiesStore.createDefaults(path, UiHudPreferences.DEFAULT.toProperties(), DESCRIPTION);
    }

    public static Result<Unit, UiError> save(Path path, UiHudPreferences preferences) {
        return UiPropertiesStore.save(path, requireNonNull(preferences).toProperties(), DESCRIPTION);
    }

    @FunctionalInterface
    interface AtomicReplacement {
        void replace(Path temporary, Path target) throws java.io.IOException;
    }

    static Result<Unit, UiError> save(Path path, UiHudPreferences preferences, AtomicReplacement replacement) {
        return UiPropertiesStore.save(path, requireNonNull(preferences).toProperties(), DESCRIPTION, replacement::replace);
    }
}
