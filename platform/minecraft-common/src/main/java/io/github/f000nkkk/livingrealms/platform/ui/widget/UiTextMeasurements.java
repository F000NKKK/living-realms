package io.github.f000nkkk.livingrealms.platform.ui.widget;

import java.util.function.ToIntFunction;
import java.util.function.IntUnaryOperator;

import static java.util.Objects.requireNonNull;

/** One font-bound, client-thread text measurement cache. Prefix widths serve both paint and hit testing. */
public final class UiTextMeasurements {
    private final ToIntFunction<String> measure;
    private final IntUnaryOperator prefix = this::prefixWidth;
    private String text = "";
    private int[] widths = new int[1];

    public UiTextMeasurements(ToIntFunction<String> measure) {
        this.measure = requireNonNull(measure);
    }

    public void update(String value) {
        if (text.equals(value)) {
            return;
        }
        int needed = value.length() + 1;
        if (widths.length < needed) {
            widths = new int[needed];
        }
        for (int i = 1; i < needed; i++) {
            widths[i] = measure.applyAsInt(value.substring(0, i));
        }
        text = value;
    }

    public String text() { return text; }
    public int width() { return widths[text.length()]; }

    /** Caller passes a trusted UTF-16 boundary in the current text. */
    public int prefixWidth(int boundary) { return widths[boundary]; }

    public int left(int x, int width) {
        return x + (width - width()) / 2;
    }

    public int nearest(double offset) {
        return UiTextCaret.nearest(text.length(), offset, prefix);
    }
}
