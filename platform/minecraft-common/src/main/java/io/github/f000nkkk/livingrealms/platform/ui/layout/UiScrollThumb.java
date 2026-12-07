package io.github.f000nkkk.livingrealms.platform.ui.layout;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Passive scrollbar geometry in viewport-relative GUI pixels. */
public record UiScrollThumb(int offset, int height) {

    public static final int MINIMUM_HEIGHT = 8;

    /** No indicator for a zero-height viewport or content that already fits. */
    public static Option<UiScrollThumb> calculate(int viewportHeight, int contentHeight,
            int scroll, int minimumHeight) {
        if (viewportHeight < 0 || contentHeight < 0 || minimumHeight <= 0) {
            throw new IllegalArgumentException("Invalid scroll dimensions");
        }
        if (viewportHeight == 0 || contentHeight <= viewportHeight) {
            return none();
        }
        int height = Math.min(viewportHeight, Math.max(minimumHeight,
                (int) ((long) viewportHeight * viewportHeight / contentHeight)));
        int maxScroll = contentHeight - viewportHeight;
        int offset = (int) ((long) (viewportHeight - height) * Math.clamp(scroll, 0, maxScroll) / maxScroll);
        return some(new UiScrollThumb(offset, height));
    }
}
