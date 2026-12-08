package io.github.f000nkkk.livingrealms.platform.ui.widget;

import java.util.function.IntUnaryOperator;

/** Map a pointer onto the nearest measured text boundary, independent of the font API. */
public final class UiTextCaret {
    private UiTextCaret() {}

    public static int nearest(int length, double offset, IntUnaryOperator prefixWidth) {
        int left = 0;
        for (int i = 0; i < length; i++) {
            int right = prefixWidth.applyAsInt(i + 1);
            if (offset < ((long) left + right) / 2.0) {
                return i;
            }
            left = right;
        }
        return length;
    }
}
