package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Small client-local signed integer form, independent of Minecraft rendering and input APIs. */
public final class WandCoordinateEditor {
    public static final int AXES = 3;
    public static final int FIELDS = 2 * AXES;
    private static final int MAX_CHARS = 11;
    private static final int MAX_PASTE_CHARS = 256;
    private final String[] values = new String[FIELDS];
    private int focus;
    private boolean replace = true;
    private Option<WandUiAction.Coordinates> cached = none();
    private boolean changed = true;

    public WandCoordinateEditor(Option<BlockPoint> first, Option<BlockPoint> second) {
        java.util.Arrays.fill(values, "");
        requireNonNull(first).inspect(point -> setPoint(0, point));
        requireNonNull(second).inspect(point -> setPoint(AXES, point));
    }

    private void setPoint(int offset, BlockPoint point) {
        values[offset] = Integer.toString(point.x());
        values[offset + 1] = Integer.toString(point.y());
        values[offset + 2] = Integer.toString(point.z());
    }

    public String value(int index) { return values[index]; }
    public int focus() { return focus; }

    public void focus(int index) {
        if (index < 0 || index >= FIELDS) {
            throw new IllegalArgumentException("Invalid trusted coordinate field");
        }
        focus = index;
        replace = true;
    }

    public void step(boolean forward) {
        focus(Math.floorMod(focus + (forward ? 1 : -1), FIELDS));
    }

    public void type(char character) {
        if (character != '-' && (character < '0' || character > '9')) {
            return;
        }
        String current = replace ? "" : values[focus];
        if (current.length() >= MAX_CHARS || (character == '-' && !current.isEmpty())) {
            return;
        }
        values[focus] = current + character;
        changed = true;
        replace = false;
    }

    /**
     * Replace the focused axis, focused point (XYZ), or both points (XYZ XYZ).
     * Validate the entire bounded clipboard payload before changing any field.
     */
    public boolean paste(String clipboard) {
        if (clipboard == null || clipboard.length() > MAX_PASTE_CHARS) {
            return false;
        }
        var tokens = clipboard.strip().split("[\\s,;]+", -1);
        int start = switch (tokens.length) {
            case 1 -> focus;
            case AXES -> focus / AXES * AXES;
            case FIELDS -> 0;
            default -> -1;
        };
        if (start < 0) {
            return false;
        }
        for (var token : tokens) {
            if (token.length() > MAX_CHARS || parse(token).isNone()) {
                return false;
            }
        }
        System.arraycopy(tokens, 0, values, start, tokens.length);
        changed = true;
        replace = true;
        return true;
    }

    public void erase() {
        var current = values[focus];
        if (replace || current.isEmpty()) {
            values[focus] = "";
        } else {
            values[focus] = current.substring(0, current.length() - 1);
        }
        replace = false;
        changed = true;
    }

    public Option<WandUiAction.Coordinates> action() {
        if (changed) {
            cached = parseAction();
            changed = false;
        }
        return cached;
    }

    private Option<WandUiAction.Coordinates> parseAction() {
        int[] parsed = new int[FIELDS];
        for (int i = 0; i < FIELDS; i++) {
            var value = parse(values[i]);
            if (value instanceof io.github.f000nkkk.livingrealms.foundation.types.Some<Integer>(var number)) {
                parsed[i] = number;
            } else {
                return none();
            }
        }
        return some(new WandUiAction.Coordinates(new BlockPoint(parsed[0], parsed[1], parsed[2]),
                new BlockPoint(parsed[3], parsed[4], parsed[5])));
    }

    private static Option<Integer> parse(String value) {
        if (value.isEmpty() || value.equals("-")) {
            return none();
        }
        boolean negative = value.charAt(0) == '-';
        long magnitude = 0;
        long limit = negative ? -(long) Integer.MIN_VALUE : Integer.MAX_VALUE;
        for (int i = negative ? 1 : 0; i < value.length(); i++) {
            char digit = value.charAt(i);
            if (digit < '0' || digit > '9') {
                return none();
            }
            magnitude = magnitude * 10 + digit - '0';
            if (magnitude > limit) {
                return none();
            }
        }
        return some((int) (negative ? -magnitude : magnitude));
    }
}
