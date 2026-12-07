package io.github.f000nkkk.livingrealms.platform.ui.widget;

/** A discrete integer slider model; pixel mapping and keyboard steps share the same range. */
public final class UiSlider {

    private final int minimum;
    private final int maximum;
    private int value;

    public UiSlider(int minimum, int maximum, int value) {
        if (minimum >= maximum || value < minimum || value > maximum) {
            throw new IllegalArgumentException("Invalid slider range or value");
        }
        this.minimum = minimum;
        this.maximum = maximum;
        this.value = value;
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
