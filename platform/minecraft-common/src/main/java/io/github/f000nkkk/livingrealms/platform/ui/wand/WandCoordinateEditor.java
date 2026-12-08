package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Some;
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
    private int caret;
    private String editingDisplay = "";
    private Option<WandUiAction.Coordinates> cached = none();
    private Option<Cuboid> cachedBounds = none();
    private boolean changed = true;

    public WandCoordinateEditor(Option<BlockPoint> first, Option<BlockPoint> second) {
        java.util.Arrays.fill(values, "");
        requireNonNull(first).inspect(point -> setPoint(0, point));
        requireNonNull(second).inspect(point -> setPoint(AXES, point));
        selectAll();
    }

    private void setPoint(int offset, BlockPoint point) {
        values[offset] = Integer.toString(point.x());
        values[offset + 1] = Integer.toString(point.y());
        values[offset + 2] = Integer.toString(point.z());
    }

    public String value(int index) { return values[index]; }
    public int focus() { return focus; }
    public int caret() { return caret; }
    public boolean selectedAll() { return replace; }

    /** Cached presentation; no string rebuilding on the render path. */
    public String displayValue(int index) {
        return index == focus && !replace ? editingDisplay : values[index];
    }

    public void selectAll() {
        replace = true;
        caret = values[focus].length();
    }

    public void moveCaret(boolean forward) {
        if (replace) {
            moveToBoundary(forward);
            return;
        }
        placeCaret(caret + (forward ? 1 : -1));
    }

    public void moveToBoundary(boolean end) {
        placeCaret(end ? values[focus].length() : 0);
    }

    /** Pointer position or navigation changes only the presentation, never the action cache. */
    public void placeCaret(int position) {
        caret = Math.clamp(position, 0, values[focus].length());
        replace = false;
        refreshDisplay();
    }

    private void refreshDisplay() {
        var current = values[focus];
        editingDisplay = current.substring(0, caret) + "|" + current.substring(caret);
    }

    private void edit(String next, int nextCaret) {
        values[focus] = next;
        caret = nextCaret;
        replace = false;
        changed = true;
        refreshDisplay();
    }

    public void focus(int index) {
        if (index < 0 || index >= FIELDS) {
            throw new IllegalArgumentException("Invalid trusted coordinate field");
        }
        focus = index;
        selectAll();
    }

    public void step(boolean forward) {
        focus(Math.floorMod(focus + (forward ? 1 : -1), FIELDS));
    }

    public void type(char character) {
        if (character != '-' && (character < '0' || character > '9')) {
            return;
        }
        String current = replace ? "" : values[focus];
        int position = replace ? 0 : caret;
        if (current.length() >= MAX_CHARS) {
            return;
        }
        // A minus can only precede digits, and no digit can precede an existing minus.
        if (character == '-') {
            if (position != 0 || current.startsWith("-")) {
                return;
            }
        } else if (position == 0 && current.startsWith("-")) {
            return;
        }
        edit(current.substring(0, position) + character + current.substring(position), position + 1);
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
        selectAll();
        return true;
    }

    /** Shift the active axis of one or both corners, atomically and without signed overflow. */
    public boolean nudge(int delta, boolean both) {
        if (delta == 0) {
            return true;
        }
        var active = shifted(values[focus], delta);
        if (!(active instanceof Some<Integer>(var next))) {
            return false;
        }
        if (both) {
            int opposite = (focus + AXES) % FIELDS;
            var other = shifted(values[opposite], delta);
            if (!(other instanceof Some<Integer>(var otherNext))) {
                return false;
            }
            values[opposite] = Integer.toString(otherNext);
        }
        String value = Integer.toString(next);
        edit(value, value.length());
        selectAll();
        return true;
    }

    private static Option<Integer> shifted(String text, int delta) {
        return parse(text).andThen(number -> {
            long next = (long) number + delta;
            return next < Integer.MIN_VALUE || next > Integer.MAX_VALUE ? none() : some((int) next);
        });
    }

    public Option<Cuboid> bounds() {
        action();
        return cachedBounds;
    }

    public void erase() {
        erase(false);
    }

    public void eraseForward() {
        erase(true);
    }

    private void erase(boolean forward) {
        var current = values[focus];
        if (replace) {
            edit("", 0);
            return;
        }
        int start = forward ? caret : caret - 1;
        if (start < 0 || start >= current.length()) {
            return;
        }
        edit(current.substring(0, start) + current.substring(start + 1), start);
    }

    public Option<WandUiAction.Coordinates> action() {
        if (changed) {
            cached = parseAction();
            cachedBounds = cached.map(value -> Cuboid.between(value.first(), value.second()));
            changed = false;
        }
        return cached;
    }

    private Option<WandUiAction.Coordinates> parseAction() {
        int[] parsed = new int[FIELDS];
        for (int i = 0; i < FIELDS; i++) {
            var value = parse(values[i]);
            if (value instanceof Some<Integer>(var number)) {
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
