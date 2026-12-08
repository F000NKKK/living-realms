package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Some;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.ui.widget.UiTextSelection;
import io.github.f000nkkk.livingrealms.platform.ui.widget.UiTextHistory;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Small client-local signed integer form, independent of Minecraft rendering and input APIs. */
public final class WandCoordinateEditor {
    public static final int AXES = 3;
    public static final int FIELDS = 2 * AXES;
    private static final SpatialAxisManipulator.Axis[] WORLD_AXES = SpatialAxisManipulator.Axis.values();
    private static final int MAX_CHARS = 11;
    private static final int MAX_PASTE_CHARS = 256;
    private static final String SIZE_COMMAND = "size";
    private static final long MAX_EXTENT = 1L << Integer.SIZE;
    private static final int MAX_EXTENT_CHARS = 10;
    private final String[] values = new String[FIELDS];
    // Fixed six-field, owner-thread scratch. Keep immutable source identities and primitive parse results.
    private static final long INVALID_COORDINATE = Long.MIN_VALUE;
    private final String[] parsedText = new String[FIELDS];
    private final long[] parsedValues = new long[FIELDS];
    private BlockPoint parsedFirst;
    private BlockPoint parsedSecond;
    private int focus;
    private final UiTextSelection selection = new UiTextSelection();
    private final UiTextHistory history;
    private Option<WandUiAction.Coordinates> cached = none();
    private Option<Cuboid> cachedBounds = none();
    private boolean changed = true;
    private static final double DRAG_PIXELS_PER_STEP = 6.0;
    private AxisDrag axisDrag;
    private long axisDragDelta;
    private Option<WorldDrag> worldDrag = none();

    private record WorldDrag(BlockPoint anchor, SpatialAxisManipulator.Axis axis) {}
    private record AxisDrag(int field, double origin, double unitsPerStep, int step, boolean both,
            int active, int opposite, String originalActive, String originalOpposite) {}

    public WandCoordinateEditor(Option<BlockPoint> first, Option<BlockPoint> second) {
        java.util.Arrays.fill(values, "");
        requireNonNull(first).inspect(point -> setPoint(0, point));
        requireNonNull(second).inspect(point -> setPoint(AXES, point));
        history = new UiTextHistory(values);
        selectAll();
    }

    private void setPoint(int offset, BlockPoint point) {
        values[offset] = Integer.toString(point.x());
        values[offset + 1] = Integer.toString(point.y());
        values[offset + 2] = Integer.toString(point.z());
    }

    public String value(int index) { return values[index]; }
    public int focus() { return focus; }
    public int caret() { return selection.caret(); }
    public int selectionStart() { return selection.start(); }
    public int selectionEnd() { return selection.end(); }
    public boolean selectedAll() {
        return selection.start() == 0 && selection.end() == values[focus].length();
    }

    /** Preserve whole-axis copy when no range is selected. */
    public String copyText() {
        return selection.hasRange() ? values[focus].substring(selection.start(), selection.end()) : values[focus];
    }

    /** Export both complete logical points in the same format accepted by paste. */
    public Option<String> copyCoordinates() {
        return action().map(ignored -> String.join(" ", values));
    }

    public void selectAll() {
        selection.selectAll(values[focus].length());
    }

    public void moveCaret(boolean forward) {
        moveCaret(forward, false);
    }

    public void moveCaret(boolean forward, boolean extend) {
        selection.move(forward, values[focus].length(), extend);
    }

    public void moveToBoundary(boolean end) {
        moveToBoundary(end, false);
    }

    public void moveToBoundary(boolean end, boolean extend) {
        placeCaret(end ? values[focus].length() : 0, extend);
    }

    public void placeCaret(int position) {
        placeCaret(position, false);
    }

    public void placeCaret(int position, boolean extend) {
        selection.place(position, values[focus].length(), extend);
    }

    private void edit(String next, int nextCaret) {
        values[focus] = next;
        selection.place(nextCaret, next.length(), false);
        recordEdit();
    }

    private void recordEdit() {
        if (history.record(values)) {
            changed = true;
        }
    }

    public boolean undo() {
        if (!history.undo(values)) {
            return false;
        }
        changed = true;
        selectAll();
        return true;
    }

    public boolean redo() {
        if (!history.redo(values)) {
            return false;
        }
        changed = true;
        selectAll();
        return true;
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

    /** Accept actual Unicode input events; reject non-ASCII digits before narrowing. */
    public void type(int character) {
        if (character != '-' && (character < '0' || character > '9')) {
            return;
        }
        String value = values[focus];
        int position = selection.start();
        String current = value.substring(0, position) + value.substring(selection.end());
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
        edit(current.substring(0, position) + (char) character + current.substring(position), position + 1);
    }

    /**
     * Replace the focused axis, focused point (XYZ), or both points (XYZ XYZ).
     * Validate the entire bounded clipboard payload before changing any field.
     */
    public boolean paste(String clipboard) {
        if (!(tokens(clipboard) instanceof Some<String[]>(var tokens))) {
            return false;
        }
        if (tokens.length == AXES + 1 && tokens[0].equals(SIZE_COMMAND)) {
            return pasteSize(tokens);
        }
        int start = switch (tokens.length) {
            case 1 -> focus;
            case AXES -> focus / AXES * AXES;
            case FIELDS -> 0;
            default -> -1;
        };
        if (start < 0) {
            return false;
        }
        for (int i = 0; i < tokens.length; i++) {
            var resolved = resolve(tokens[i], values[start + i]);
            if (!(resolved instanceof Some<String>(var value))) {
                return false;
            }
            tokens[i] = value;
        }
        System.arraycopy(tokens, 0, values, start, tokens.length);
        recordEdit();
        selectAll();
        return true;
    }

    private boolean pasteSize(String[] tokens) {
        long[] sizes = new long[AXES];
        for (int i = 0; i < AXES; i++) {
            if (!(parseExtent(tokens[i + 1]) instanceof Some<Long>(var size))) {
                return false;
            }
            sizes[i] = size;
        }
        return resizeTo(sizes[0], sizes[1], sizes[2]);
    }

    private static Option<Long> parseExtent(String text) {
        if (text.isEmpty() || text.length() > MAX_EXTENT_CHARS) {
            return none();
        }
        long size = 0;
        for (int i = 0; i < text.length(); i++) {
            char digit = text.charAt(i);
            if (digit < '0' || digit > '9') {
                return none();
            }
            size = size * 10 + digit - '0';
        }
        return size > 0 && size <= MAX_EXTENT ? some(size) : none();
    }

    private static Option<String[]> tokens(String clipboard) {
        if (clipboard == null || clipboard.length() > MAX_PASTE_CHARS) {
            return none();
        }
        return some(clipboard.strip().split("[\\s,;]+", -1));
    }

    /** Relative clipboard tokens are based on the current form value, not player position. */
    private static Option<String> resolve(String token, String current) {
        if (token.startsWith("~")) {
            String offset = token.substring(1);
            return (offset.isEmpty() ? some(0) : parse(offset))
                    .andThen(delta -> shifted(current, delta)).map(String::valueOf);
        }
        return parse(token).map(ignored -> token);
    }

    /** Paste a signed XYZ displacement and move the entire region as one operation. */
    public boolean pasteTranslation(String clipboard) {
        if (!(tokens(clipboard) instanceof Some<String[]>(var tokens)) || tokens.length != AXES) {
            return false;
        }
        int[] offsets = new int[AXES];
        for (int i = 0; i < AXES; i++) {
            if (!(parse(tokens[i]) instanceof Some<Integer>(var delta))) {
                return false;
            }
            offsets[i] = delta;
        }
        return translate(offsets[0], offsets[1], offsets[2]);
    }

    /** Preserve both logical corners and the extent; no partial change on invalid input. */
    public boolean translate(int dx, int dy, int dz) {
        int[] offsets = {dx, dy, dz};
        String[] translated = new String[FIELDS];
        for (int i = 0; i < FIELDS; i++) {
            if (!(shifted(values[i], offsets[i % AXES]) instanceof Some<Integer>(var number))) {
                return false;
            }
            translated[i] = Integer.toString(number);
        }
        if (java.util.Arrays.equals(values, translated)) {
            return true;
        }
        System.arraycopy(translated, 0, values, 0, FIELDS);
        recordEdit();
        selectAll();
        return true;
    }

    /** Begin a bounded gesture. The caller ends it before routing any unrelated input. */
    public boolean beginAxisDrag(double pointerX, WandCoordinateStep step, boolean fast, boolean both) {
        return beginDrag(pointerX, DRAG_PIXELS_PER_STEP, step.amount(fast), both);
    }

    /** Pick a guide on the active logical point; subsequent rays use the original anchor. */
    public boolean beginWorldDrag(SpatialAxisManipulator.Ray ray, WandCoordinateStep step, boolean fast, boolean both) {
        return beginWorldDrag(ray, step, fast, both, SpatialAxisManipulator.GuideScale.NEAR);
    }

    public boolean beginWorldDrag(SpatialAxisManipulator.Ray ray, WandCoordinateStep step, boolean fast, boolean both,
            SpatialAxisManipulator.GuideScale scale) {
        if (axisDrag != null || !(action() instanceof Some<WandUiAction.Coordinates>(var corners))) {
            return false;
        }
        boolean second = focus >= AXES;
        var anchor = second ? corners.second() : corners.first();
        var axis = WORLD_AXES[focus % AXES];
        if (!(SpatialAxisManipulator.pick(ray, anchor, axis, scale) instanceof Some<SpatialAxisManipulator.Hit>(var hit))) {
            return false;
        }
        focus((second ? AXES : 0) + hit.axis().ordinal());
        int amount = step.amount(fast);
        // action() already validated all six values. Do not parse them again or introduce
        // a second admission path after focus has changed.
        var opposite = second ? corners.first() : corners.second();
        startDrag(hit.coordinate(), amount, amount, both,
                axisValue(anchor, hit.axis()), axisValue(opposite, hit.axis()));
        worldDrag = some(new WorldDrag(anchor, hit.axis()));
        return true;
    }

    private static int axisValue(BlockPoint point, SpatialAxisManipulator.Axis axis) {
        return switch (axis) {
            case X -> point.x();
            case Y -> point.y();
            case Z -> point.z();
        };
    }

    /** World-space movement is snapped to the configured increment, not to screen pixels. */
    public boolean dragWorld(SpatialAxisManipulator.Ray ray) {
        return worldDrag.isSomeAnd(drag -> SpatialAxisManipulator.project(ray, drag.anchor(), drag.axis())
                .isSomeAnd(this::updateDrag));
    }

    private boolean beginDrag(double pointerX, double unitsPerStep, int amount, boolean both) {
        if (axisDrag != null || !Double.isFinite(pointerX)
                || !(parse(values[focus]) instanceof Some<Integer>(var active))) {
            return false;
        }
        int other = (focus + AXES) % FIELDS;
        int opposite = 0;
        if (both) {
            if (!(parse(values[other]) instanceof Some<Integer>(var number))) {
                return false;
            }
            opposite = number;
        }
        startDrag(pointerX, unitsPerStep, amount, both, active, opposite);
        return true;
    }

    private void startDrag(double pointer, double unitsPerStep, int amount, boolean both,
            int active, int opposite) {
        int other = (focus + AXES) % FIELDS;
        axisDrag = new AxisDrag(focus, pointer, unitsPerStep, amount, both,
                active, opposite, values[focus], values[other]);
        axisDragDelta = 0;
    }

    /** Preview from the original values, not accumulated rounding; no history allocation per event. */
    public boolean dragAxis(double pointerX) {
        return worldDrag.isNone() && updateDrag(pointerX);
    }

    private boolean updateDrag(double pointerX) {
        var drag = axisDrag;
        if (drag == null || !Double.isFinite(pointerX)) {
            return false;
        }
        double ticks = (pointerX - drag.origin()) / drag.unitsPerStep();
        double integral = ticks < 0 ? Math.ceil(ticks) : Math.floor(ticks);
        if (integral < -0xffffffffL || integral > 0xffffffffL) {
            return false;
        }
        long delta = (long) integral * drag.step();
        if (delta == axisDragDelta) {
            return true;
        }
        long next = drag.active() + delta;
        long otherNext = drag.opposite() + delta;
        if (next < Integer.MIN_VALUE || next > Integer.MAX_VALUE
                || (drag.both() && (otherNext < Integer.MIN_VALUE || otherNext > Integer.MAX_VALUE))) {
            return false;
        }
        axisDragDelta = delta;
        values[drag.field()] = delta == 0 ? drag.originalActive() : Long.toString(next);
        if (drag.both()) {
            values[(drag.field() + AXES) % FIELDS] = delta == 0 ? drag.originalOpposite() : Long.toString(otherNext);
        }
        changed = true;
        selectAll();
        return true;
    }

    public boolean draggingAxis() {
        return axisDrag != null;
    }

    public boolean draggingWorld() {
        return worldDrag.isSome();
    }

    /** Release commits one history entry; cancelling restores exact original text, including leading zeroes. */
    public boolean endAxisDrag(boolean commit) {
        var drag = axisDrag;
        if (drag == null) {
            return false;
        }
        axisDrag = null;
        worldDrag = none();
        if (commit) {
            recordEdit();
        } else if (axisDragDelta != 0) {
            values[drag.field()] = drag.originalActive();
            if (drag.both()) {
                values[(drag.field() + AXES) % FIELDS] = drag.originalOpposite();
            }
            changed = true;
            selectAll();
        }
        return true;
    }

    /** Set all three axes of the selected logical corner as one history operation. */
    public boolean capture(Option<BlockPoint> target, int minY, int maxY) {
        if (!(target instanceof Some<BlockPoint>(var point))
                || !WandCoordinateLimits.allows(Cuboid.between(point, point), minY, maxY)) {
            return false;
        }
        setPoint(focus / AXES * AXES, point);
        recordEdit();
        selectAll();
        return true;
    }

    /** One wheel event moves by one chosen increment, regardless of device event magnitude. */
    public boolean scrollAxis(int field, double vertical, WandCoordinateStep step, boolean fast, boolean both) {
        if (field < 0 || field >= FIELDS || !Double.isFinite(vertical) || vertical == 0) {
            return false;
        }
        focus(field);
        int delta = step.amount(fast);
        return nudge(vertical > 0 ? delta : -delta, both);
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

    /**
     * Change the inclusive extent of the focused axis, holding the opposite corner fixed.
     * Positive delta grows away from the anchor; negative delta shrinks without crossing it.
     * A singleton grows toward negative coordinates for point one and positive for point two.
     */
    public boolean resize(int delta) {
        if (delta == 0) {
            return true;
        }
        int opposite = (focus + AXES) % FIELDS;
        if (!(parse(values[focus]) instanceof Some<Integer>(var active))
                || !(parse(values[opposite]) instanceof Some<Integer>(var anchor))) {
            return false;
        }
        long difference = (long) active - anchor;
        long distance = Math.abs(difference) + delta;
        if (distance < 0) {
            return false;
        }
        if (!(resized(active, anchor, distance, focus >= AXES) instanceof Some<Integer>(var next))) {
            return false;
        }
        String text = Integer.toString(next);
        edit(text, text.length());
        selectAll();
        return true;
    }

    /** Set inclusive XYZ extents in one history operation, anchoring the opposite logical point. */
    public boolean resizeTo(long x, long y, long z) {
        long[] sizes = {x, y, z};
        String[] result = new String[AXES];
        int moving = focus / AXES * AXES;
        int fixed = (moving + AXES) % FIELDS;
        for (int i = 0; i < AXES; i++) {
            long size = sizes[i];
            if (size <= 0 || size > MAX_EXTENT
                    || !(parse(values[moving + i]) instanceof Some<Integer>(var active))
                    || !(parse(values[fixed + i]) instanceof Some<Integer>(var anchor))
                    || !(resized(active, anchor, size - 1, moving == AXES) instanceof Some<Integer>(var next))) {
                return false;
            }
            result[i] = next == active ? values[moving + i] : Integer.toString(next);
        }
        System.arraycopy(result, 0, values, moving, AXES);
        recordEdit();
        selectAll();
        return true;
    }

    private static Option<Integer> resized(int active, int anchor, long distance, boolean second) {
        boolean positive = active > anchor || (active == anchor && second);
        long next = positive ? (long) anchor + distance : (long) anchor - distance;
        return next < Integer.MIN_VALUE || next > Integer.MAX_VALUE ? none() : some((int) next);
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
        if (selection.hasRange()) {
            int start = selection.start();
            edit(current.substring(0, start) + current.substring(selection.end()), start);
            return;
        }
        int start = forward ? caret() : caret() - 1;
        if (start < 0 || start >= current.length()) {
            return;
        }
        edit(current.substring(0, start) + current.substring(start + 1), start);
    }

    public Option<WandUiAction.Coordinates> action() {
        if (changed) {
            var next = parseAction();
            if (next != cached) {
                cached = next;
                cachedBounds = next.map(value -> Cuboid.between(value.first(), value.second()));
            }
            changed = false;
        }
        return cached;
    }

    private Option<WandUiAction.Coordinates> parseAction() {
        for (int i = 0; i < FIELDS; i++) {
            String text = values[i];
            if (parsedText[i] != text) {
                parsedValues[i] = parseCoordinate(text);
                parsedText[i] = text;
            }
            if (parsedValues[i] == INVALID_COORDINATE) {
                return none();
            }
        }
        var first = parsedPoint(0, parsedFirst);
        var second = parsedPoint(AXES, parsedSecond);
        // Text history preserves leading zeroes, while geometry depends only on numeric coordinates.
        if (first == parsedFirst && second == parsedSecond && cached.isSome()) {
            return cached;
        }
        parsedFirst = first;
        parsedSecond = second;
        return some(new WandUiAction.Coordinates(first, second));
    }

    private BlockPoint parsedPoint(int start, BlockPoint previous) {
        int x = (int) parsedValues[start];
        int y = (int) parsedValues[start + 1];
        int z = (int) parsedValues[start + 2];
        if (previous != null && previous.x() == x && previous.y() == y && previous.z() == z) {
            return previous;
        }
        return new BlockPoint(x, y, z);
    }

    private static Option<Integer> parse(String value) {
        long number = parseCoordinate(value);
        return number == INVALID_COORDINATE ? none() : some((int) number);
    }

    /** All valid signed int coordinates fit in a long; the sentinel cannot collide with them. */
    private static long parseCoordinate(String value) {
        if (value.isEmpty() || value.length() > MAX_CHARS || value.equals("-")) {
            return INVALID_COORDINATE;
        }
        boolean negative = value.charAt(0) == '-';
        long magnitude = 0;
        long limit = negative ? -(long) Integer.MIN_VALUE : Integer.MAX_VALUE;
        for (int i = negative ? 1 : 0; i < value.length(); i++) {
            char digit = value.charAt(i);
            if (digit < '0' || digit > '9') {
                return INVALID_COORDINATE;
            }
            magnitude = magnitude * 10 + digit - '0';
            if (magnitude > limit) {
                return INVALID_COORDINATE;
            }
        }
        return negative ? -magnitude : magnitude;
    }
}
