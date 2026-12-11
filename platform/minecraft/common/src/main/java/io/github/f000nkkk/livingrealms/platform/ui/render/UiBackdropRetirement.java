package io.github.f000nkkk.livingrealms.platform.ui.render;

import java.util.function.BooleanSupplier;

import static java.util.Objects.requireNonNull;

/** Ordering contract for one pending GPU generation retirement, called by the render owner. */
public final class UiBackdropRetirement {
    private UiBackdropRetirement() {}

    /**
     * A normal timeout leaves both resources untouched. Once completion is confirmed,
     * release the fence before destroying the targets. If either operation fails,
     * the caller must quarantine the generation rather than retrying or replacing it.
     * Target storage and accounting remain owned by the existing LRMS scope.
     */
    public static boolean finish(BooleanSupplier completed, Runnable closeFence, Runnable closeTargets) {
        requireNonNull(completed);
        requireNonNull(closeFence);
        requireNonNull(closeTargets);
        if (!completed.getAsBoolean()) {
            return false;
        }
        closeFence.run();
        closeTargets.run();
        return true;
    }
}
