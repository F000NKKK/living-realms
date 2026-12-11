package io.github.f000nkkk.livingrealms.platform.ui.widget;

import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.platform.ui.UiError;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** A discrete integer slider model; pixel mapping and keyboard steps share the same range. */
public final class UiSlider {

    private final int minimum;
    private final int maximum;
    private int value;

    /** Trusted range; external inputs must use create. */
    public UiSlider(int minimum, int maximum, int value) {
        if (!valid(minimum, maximum, value)) {
            throw new IllegalArgumentException("Invalid slider range or value");
        }
        this.minimum = minimum;
        this.maximum = maximum;
        this.value = value;
    }

    public static Result<UiSlider, UiError> create(int minimum, int maximum, int value) {
        return valid(minimum, maximum, value) ? ok(new UiSlider(minimum, maximum, value)) : err(UiError.INVALID_SLIDER);
    }

    private static boolean valid(int minimum, int maximum, int value) {
        return minimum < maximum && value >= minimum && value <= maximum;
    }

    public int value() {
        return value;
    }

    public double fraction() {
        return ((long) value - minimum) / (double) ((long) maximum - minimum);
    }

    /** Map a pointer onto the inclusive endpoints of the track, clamping overshoot. */
    public boolean select(double pointer, int start, int length) {
        if (!Double.isFinite(pointer) || length <= 0) {
            return false;
        }
        double fraction = Math.clamp((pointer - start) / length, 0.0, 1.0);
        long selected = minimum + Math.round(fraction * ((long) maximum - minimum));
        return change(selected);
    }

    /** Keyboard, wheel and accessibility input can use the same integer increments. */
    public boolean step(int delta) {
        return change((long) value + delta);
    }

    private boolean change(long next) {
        int selected = (int) Math.clamp(next, minimum, maximum);
        if (selected == value) {
            return false;
        }
        value = selected;
        return true;
    }
}
