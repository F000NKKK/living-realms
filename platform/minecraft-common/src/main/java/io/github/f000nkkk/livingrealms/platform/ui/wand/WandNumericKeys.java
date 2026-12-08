package io.github.f000nkkk.livingrealms.platform.ui.wand;

/**
 * Numeric physical input for Minecraft 26.3's SDL scancode ABI.
 * Do not interpret these as GLFW keycodes or ASCII, and do not rely on text/IME delivery.
 */
public final class WandNumericKeys {
    private static final int ROW_ZERO = 39;
    private static final int PAD_ZERO = 98;
    private static final int ROW_ONE = 30;
    private static final int PAD_ONE = 89;
    private static final int ROW_TWO = 31;
    private static final int PAD_TWO = 90;
    private static final int ROW_THREE = 32;
    private static final int PAD_THREE = 91;
    private static final int ROW_FOUR = 33;
    private static final int PAD_FOUR = 92;
    private static final int ROW_FIVE = 34;
    private static final int PAD_FIVE = 93;
    private static final int ROW_SIX = 35;
    private static final int PAD_SIX = 94;
    private static final int ROW_SEVEN = 36;
    private static final int PAD_SEVEN = 95;
    private static final int ROW_EIGHT = 37;
    private static final int PAD_EIGHT = 96;
    private static final int ROW_NINE = 38;
    private static final int PAD_NINE = 97;
    private static final int ROW_MINUS = 45;
    private static final int PAD_MINUS = 86;
    private static final int NOT_NUMERIC = -1;

    private WandNumericKeys() {}

    /** One physical press/repeat produces at most one character. */
    public static boolean type(WandCoordinateEditor editor, int scancode) {
        int character = switch (scancode) {
            case ROW_ZERO, PAD_ZERO -> '0';
            case ROW_ONE, PAD_ONE -> '1';
            case ROW_TWO, PAD_TWO -> '2';
            case ROW_THREE, PAD_THREE -> '3';
            case ROW_FOUR, PAD_FOUR -> '4';
            case ROW_FIVE, PAD_FIVE -> '5';
            case ROW_SIX, PAD_SIX -> '6';
            case ROW_SEVEN, PAD_SEVEN -> '7';
            case ROW_EIGHT, PAD_EIGHT -> '8';
            case ROW_NINE, PAD_NINE -> '9';
            case ROW_MINUS, PAD_MINUS -> '-';
            default -> NOT_NUMERIC;
        };
        if (character == NOT_NUMERIC) {
            return false;
        }
        editor.type(character);
        return true;
    }
}
