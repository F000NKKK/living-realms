package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandHudSettingsLayout.Control;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static java.util.Objects.requireNonNull;

/** One pointer gesture against the painted HUD settings geometry; confined to the client thread. */
public final class WandHudSettingsPointer {
    private Option<WandHudSettingsLayout> layout = none();
    private Option<Control> captured = none();

    public void paint(Option<WandHudSettingsLayout> current) {
        requireNonNull(current);
        if (!layout.equals(current)) {
            cancel();
        }
        layout = current;
    }

    public Option<WandHudSettingsLayout> layout() {
        return layout;
    }

    public void invalidateLayout() {
        layout = none();
        cancel();
    }

    public Option<Control> press(double x, double y) {
        captured = layout.andThen(value -> value.hit(x, y));
        return captured;
    }

    public Option<Control> slider() {
        return captured.filter(Control::isSlider);
    }

    /** Consume capture once; sliders are updated separately, never activated as buttons. */
    public Option<Control> release(double x, double y) {
        var previous = captured;
        cancel();
        return previous.filter(control -> !control.isSlider()
                && layout.isSomeAnd(value -> value.control(control).contains(x, y)));
    }

    /** A keyboard/wheel operation supersedes pointer capture without discarding the local draft. */
    public void cancel() {
        captured = none();
    }
}
