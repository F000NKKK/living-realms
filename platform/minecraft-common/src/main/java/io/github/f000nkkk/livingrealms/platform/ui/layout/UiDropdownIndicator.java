package io.github.f000nkkk.livingrealms.platform.ui.layout;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Font-independent downward triangle and exclusive label bounds, control-relative. */
public record UiDropdownIndicator(int centerX, int top, int labelWidth) {
    public static final int HEIGHT = 4;
    private static final int WIDTH = 2 * HEIGHT - 1;

    public static Option<UiDropdownIndicator> fit(int width, int height, int inset) {
        if (inset < 0 || height < HEIGHT || width <= WIDTH + 3L * inset) {
            return none();
        }
        int labelWidth = width - WIDTH - inset;
        return some(new UiDropdownIndicator(width - inset - HEIGHT, (height - HEIGHT) / 2, labelWidth));
    }
}
