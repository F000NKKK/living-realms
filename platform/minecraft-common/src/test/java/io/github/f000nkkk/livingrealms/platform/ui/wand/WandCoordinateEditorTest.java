package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class WandCoordinateEditorTest {
    @Test
    void exactIntegerEdgesAreValidForEditingAndDraggingBothCorners() {
        for (int edge : new int[]{Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            int delta = edge == Integer.MIN_VALUE ? -1 : 1;
            var input = editorAtX(edge - delta, edge - delta);
            assertTrue(input.nudge(delta, true));
            assertEquals(Integer.toString(edge), input.value(0));
            assertEquals(Integer.toString(edge), input.value(3));
            assertTrue(input.selectedAll());
            assertFalse(input.nudge(delta, true));
            assertTrue(input.undo());
            assertTrue(input.selectedAll());
            assertTrue(input.beginAxisDrag(0, WandCoordinateStep.ONE, false, true));
            assertTrue(input.dragAxis(6 * delta));
            assertEquals(Integer.toString(edge), input.value(0));
            assertEquals(Integer.toString(edge), input.value(3));
            assertTrue(input.selectedAll());
            assertFalse(input.dragAxis(12 * delta));
            assertTrue(input.endAxisDrag(false));
            assertEquals(Integer.toString(edge - delta), input.value(0));

            var farAnchor = editorAtX(edge == Integer.MIN_VALUE ? Integer.MAX_VALUE : Integer.MIN_VALUE,
                    edge == Integer.MIN_VALUE ? Integer.MAX_VALUE : Integer.MIN_VALUE);
            assertTrue(farAnchor.beginAxisDrag(0, WandCoordinateStep.ONE, false, true));
            assertTrue(farAnchor.dragAxis(0xffffffffL * 6.0 * delta));
            assertEquals(Integer.toString(edge), farAnchor.value(0));
            assertEquals(Integer.toString(edge), farAnchor.value(3));
            assertFalse(farAnchor.dragAxis(0x100000000L * 6.0 * delta));
        }
    }

    @Test
    void pastedSizeAcceptsFullIntegerLatticeAndRejectsLargerExtent() {
        var input = editorAtX(Integer.MIN_VALUE, Integer.MAX_VALUE);
        input.moveToBoundary(false);
        assertTrue(input.paste("size 4294967296 1 1"));
        assertTrue(input.selectedAll());
        assertEquals(Integer.toString(Integer.MIN_VALUE), input.value(0));
        assertEquals(Integer.toString(Integer.MAX_VALUE), input.value(3));
        assertFalse(input.paste("size 4294967297 1 1"));
        assertFalse(input.resizeTo(4294967297L, 1, 1));
        assertFalse(input.paste("size 00000000000 1 1"));
        assertFalse(input.paste("size -1 1 1"));
        assertFalse(input.pasteTranslation("1 2"));
        assertFalse(input.pasteTranslation("1 2 nope"));

        String padded = " ".repeat(255) + "0";
        assertTrue(input.paste(padded));
        assertEquals("0", input.value(0));
        assertFalse(input.paste(" " + padded));
    }

    @Test
    void movingGeometryReselectsTheFieldForKeyboardReplacement() {
        var input = editorAtX(3, 10);
        input.moveToBoundary(false);
        assertTrue(input.translate(2, 0, 0));
        assertTrue(input.selectedAll());
        input.moveToBoundary(false);
        assertTrue(input.resize(1));
        assertTrue(input.selectedAll());
        input.moveToBoundary(false);
        assertTrue(input.resizeTo(1, 1, 1));
        assertTrue(input.selectedAll());
        input.moveToBoundary(true);
        assertTrue(input.scrollAxis(0, 1, WandCoordinateStep.ONE, false, false));
        assertEquals("13", input.value(0));
        assertTrue(input.scrollAxis(5, -1, WandCoordinateStep.ONE, false, false));
        assertEquals("-1", input.value(5));
        assertFalse(input.scrollAxis(6, 1, WandCoordinateStep.ONE, false, false));
        assertFalse(input.scrollAxis(0, 0, WandCoordinateStep.ONE, false, false));
        input.focus(0);
        input.placeCaret(1);
        input.erase();
        assertEquals("3", input.value(0));
        input.placeCaret(0);
        input.eraseForward();
        assertEquals("", input.value(0));
    }

    private static WandCoordinateEditor editorAtX(int first, int second) {
        return new WandCoordinateEditor(some(new BlockPoint(first, 0, 0)), some(new BlockPoint(second, 0, 0)));
    }

    @Test
    void numericProjectionReusesUnchangedCornersAcrossTextHistoryAndInvalidDrafts() {
        var input = new WandCoordinateEditor(some(new BlockPoint(1, 2, 0)),
                some(new BlockPoint(4, 5, Integer.MIN_VALUE)));
        var initial = input.action();
        var original = initial.toOptional().orElseThrow();
        var bounds = input.bounds();
        assertTrue(input.paste("0001"));
        assertEquals("0001", input.value(0));
        assertSame(initial, input.action());
        assertSame(bounds, input.bounds());
        assertTrue(input.undo());
        assertEquals("1", input.value(0));
        assertSame(initial, input.action());
        assertTrue(input.redo());
        assertEquals("0001", input.value(0));
        assertSame(initial, input.action());
        input.focus(2);
        assertTrue(input.paste("-0"));
        assertSame(initial, input.action());
        assertSame(bounds, input.bounds());
        for (int field = 0; field < WandCoordinateEditor.FIELDS; field++) {
            input.focus(field);
            var prior = input.action().toOptional().orElseThrow();
            assertTrue(input.paste("123"));
            var next = input.action().toOptional().orElseThrow();
            if (field < WandCoordinateEditor.AXES) {
                assertNotSame(prior.first(), next.first());
                assertSame(prior.second(), next.second());
            } else {
                assertSame(prior.first(), next.first());
                assertNotSame(prior.second(), next.second());
            }
            assertTrue(input.undo());
            assertEquals(original, input.action().toOptional().orElseThrow());
        }
        var restored = input.action().toOptional().orElseThrow();
        input.focus(0);
        input.type('-');
        assertTrue(input.action().isNone());
        assertTrue(input.bounds().isNone());
        assertTrue(input.paste("0001"));
        var recovered = input.action().toOptional().orElseThrow();
        assertSame(restored.first(), recovered.first());
        assertSame(restored.second(), recovered.second());
        assertEquals(original, recovered);
        // Later fields may change while an earlier field is invalid; validate them on recovery.
        input.focus(0);
        input.type('-');
        input.focus(5);
        assertTrue(input.paste("2147483647"));
        assertTrue(input.action().isNone());
        input.focus(0);
        assertTrue(input.paste("1"));
        assertEquals(some(new WandUiAction.Coordinates(new BlockPoint(1, 2, 0),
                new BlockPoint(4, 5, Integer.MAX_VALUE))), input.action());
    }

    @Test
    void editsSignedPointsAndValidatesWithoutExceptions() {
        var input = new WandCoordinateEditor(none(), none());
        assertTrue(input.action().isNone());
        for (int i = 0; i < WandCoordinateEditor.FIELDS; i++) {
            input.focus(i);
            for (char c : Integer.toString(i - 3).toCharArray()) input.type(c);
        }
        assertEquals(some(new WandUiAction.Coordinates(new BlockPoint(-3, -2, -1), new BlockPoint(0, 1, 2))), input.action());
        input.step(true);
        assertEquals(0, input.focus());
        input.step(false);
        assertEquals(5, input.focus());
        input.focus(0);
        input.type('-');
        assertTrue(input.action().isNone());
        input.type('2');
        input.type('-');
        input.type('x');
        input.type('/');
        assertEquals("-2", input.value(0));
        input.erase();
        assertEquals("-", input.value(0));
        input.focus(0);
        input.erase();
        input.erase();
        assertEquals("", input.value(0));
        assertThrows(IllegalArgumentException.class, () -> input.focus(-1));
        assertThrows(IllegalArgumentException.class, () -> input.focus(6));
    }

    @Test
    void clipboardReplacesAxisPointOrBothAtomically() {
        var input = new WandCoordinateEditor(some(new BlockPoint(1, 2, 3)), some(new BlockPoint(4, 5, 6)));
        input.focus(4);
        assertTrue(input.paste("-8"));
        assertEquals("-8", input.value(4));
        assertTrue(input.paste("10, -20, 30"));
        assertEquals(some(new WandUiAction.Coordinates(new BlockPoint(1, 2, 3), new BlockPoint(10, -20, 30))), input.action());
        assertTrue(input.paste("-2147483648 0 2147483647\n4;5;6"));
        var before = input.action();
        for (String invalid : new String[] {"", "-", "1 2", "1 2 3 4", "1 2 3 4 5 2147483648",
                "1 2 x", "1,2,3,", "1.5", "+1", "000000000000", "1:2", ",1,2", "9".repeat(257)}) {
            assertFalse(input.paste(invalid), invalid);
            assertSame(before, input.action());
        }
        assertFalse(input.paste(null));
        assertSame(before, input.action());
        assertTrue(input.paste("7 8 9"));
        assertEquals(some(new WandUiAction.Coordinates(new BlockPoint(Integer.MIN_VALUE, 0, Integer.MAX_VALUE),
                new BlockPoint(7, 8, 9))), input.action());
        input.type('2');
        assertEquals("2", input.value(4));
    }

    @Test
    void caretSelectionAndDirectionalDeletionPreserveSignedSyntax() {
        var input = new WandCoordinateEditor(some(new BlockPoint(123, -45, 0)), some(new BlockPoint(4, 5, 6)));
        assertTrue(input.selectedAll());
        assertEquals(3, input.caret());
        assertEquals("123", input.value(0));
        input.moveCaret(false);
        assertFalse(input.selectedAll());
        assertEquals("123", input.value(0));
        assertEquals(0, input.caret());
        assertEquals("-45", input.value(1));
        input.erase();
        input.moveCaret(false);
        assertEquals(0, input.caret());
        input.type('-');
        assertEquals("-123", input.value(0));
        assertEquals(1, input.caret());
        input.moveToBoundary(false);
        input.type('-');
        input.type('8');
        assertEquals("-123", input.value(0));
        input.moveCaret(true);
        input.type('9');
        assertEquals("-9123", input.value(0));
        assertEquals(2, input.caret());
        input.eraseForward();
        assertEquals("-923", input.value(0));
        assertEquals(2, input.caret());
        input.erase();
        assertEquals("-23", input.value(0));
        assertEquals(1, input.caret());
        input.moveToBoundary(true);
        input.eraseForward();
        input.moveCaret(true);
        assertEquals(3, input.caret());
        assertEquals("-23", input.value(0));
        input.focus(1);
        input.moveCaret(true);
        assertEquals("-45", input.value(1));
        assertEquals(3, input.caret());
        input.moveCaret(false);
        input.eraseForward();
        assertEquals("-4", input.value(1));
        input.selectAll();
        assertTrue(input.selectedAll());
        input.eraseForward();
        assertEquals("", input.value(1));
        assertEquals(0, input.caret());
        assertTrue(input.action().isNone());
        input.type('7');
        assertEquals("7", input.value(1));
        assertEquals(some(new WandUiAction.Coordinates(new BlockPoint(-23, 7, 0),
                new BlockPoint(4, 5, 6))), input.action());
    }

    @Test
    void cursorOnlyChangesDoNotInvalidateCachedActionAndPasteRestoresSelection() {
        var input = new WandCoordinateEditor(some(new BlockPoint(1, 2, 3)), some(new BlockPoint(4, 5, 6)));
        var action = input.action();
        input.moveToBoundary(false);
        input.moveCaret(true);
        input.moveToBoundary(true);
        input.eraseForward();
        assertSame(action, input.action());
        assertFalse(input.paste("1 2"));
        assertFalse(input.selectedAll());
        assertSame(action, input.action());
        assertTrue(input.paste("-12"));
        assertTrue(input.selectedAll());
        assertEquals(3, input.caret());
        input.type('0');
        assertEquals("0", input.value(0));
        assertEquals(1, input.caret());
    }

    @Test
    void acceptsActualTextCodepointsWithoutTruncatingUnicodeIntoDigits() {
        var input = new WandCoordinateEditor(some(new BlockPoint(1, 2, 3)), some(new BlockPoint(4, 5, 6)));
        input.type((int) '-');
        for (int digit = '0'; digit <= '9'; digit++) {
            input.type(digit);
        }
        assertEquals("-0123456789", input.value(0));
        input.type('0');
        assertEquals("-0123456789", input.value(0));
        input.focus(1);
        input.type(0x10000 + '7');
        input.type(0x0667);
        input.type(-1);
        assertEquals("2", input.value(1));
        assertTrue(input.selectedAll());
        input.type((int) '0');
        input.type((int) '7');
        assertEquals("07", input.value(1));
        input.focus(2);
        input.type((int) '-');
        input.type((int) '9');
        assertEquals("-9", input.value(2));
        assertEquals(some(new WandUiAction.Coordinates(new BlockPoint(-123456789, 7, -9),
                new BlockPoint(4, 5, 6))), input.action());
    }

    @Test
    void partialSelectionReplacesOnlyRangeAndPreservesSignedSyntax() {
        var input = new WandCoordinateEditor(some(new BlockPoint(-12345, 2, 3)), some(new BlockPoint(4, 5, 6)));
        var action = input.action();
        input.placeCaret(4);
        input.moveCaret(false, true);
        input.moveCaret(false, true);
        assertEquals(2, input.selectionStart());
        assertEquals(4, input.selectionEnd());
        assertEquals("23", input.copyText());
        assertSame(action, input.action());
        input.type('-');
        assertEquals("-12345", input.value(0));
        input.type('9');
        assertEquals("-1945", input.value(0));
        assertEquals(3, input.caret());
        assertEquals("-1945", input.copyText());
        input.moveToBoundary(true, true);
        assertEquals("45", input.copyText());
        input.eraseForward();
        assertEquals("-19", input.value(0));
        input.placeCaret(0);
        input.moveCaret(true, true);
        input.erase();
        assertEquals("19", input.value(0));
        input.selectAll();
        assertTrue(input.selectedAll());
        input.moveToBoundary(false, true);
        assertFalse(input.selectedAll());
        input.moveToBoundary(true, true);
        assertTrue(input.selectedAll());
        input.focus(1);
        assertTrue(input.selectedAll());
        input.placeCaret(0);
        assertFalse(input.selectedAll());
        input.placeCaret(1, true);
        assertEquals("2", input.copyText());
    }

    @Test
    void pointerCaretClampsToFieldAndDoesNotMutateValue() {
        var input = new WandCoordinateEditor(some(new BlockPoint(-123, 2, 3)), some(new BlockPoint(4, 5, 6)));
        var action = input.action();
        input.placeCaret(-100);
        assertEquals("-123", input.value(0));
        assertEquals(0, input.caret());
        input.placeCaret(100);
        assertEquals("-123", input.value(0));
        assertEquals(4, input.caret());
        input.placeCaret(2);
        assertEquals("-123", input.value(0));
        assertEquals(2, input.caret());
        assertSame(action, input.action());
        input.type('9');
        assertEquals("-1923", input.value(0));
        input.focus(1);
        input.placeCaret(0);
        input.type('7');
        assertEquals("72", input.value(1));
    }

    @Test
    void nudgeIsAtomicAndPreservesOrderAndCachedGeometry() {
        var first = new BlockPoint(10, -20, 30);
        var second = new BlockPoint(-40, 50, -60);
        var input = new WandCoordinateEditor(some(first), some(second));
        assertEquals(some(Cuboid.between(first, second)), input.bounds());
        var bounds = input.bounds();
        assertSame(bounds, input.bounds());
        assertTrue(input.nudge(0, true));
        assertSame(bounds, input.bounds());
        input.focus(3);
        assertTrue(input.nudge(5, true));
        assertEquals(some(new WandUiAction.Coordinates(new BlockPoint(15, -20, 30),
                new BlockPoint(-35, 50, -60))), input.action());
        assertTrue(input.nudge(-2, false));
        assertEquals("-37", input.value(3));
        input.focus(1);
        assertTrue(input.paste(Integer.toString(Integer.MIN_VALUE)));
        var before = input.action();
        assertFalse(input.nudge(-1, false));
        assertSame(before, input.action());
        input.focus(4);
        assertFalse(input.nudge(-1, true));
        assertSame(before, input.action());
        assertTrue(input.paste(Integer.toString(Integer.MAX_VALUE)));
        assertFalse(input.nudge(1, true));
        input.selectAll();
        input.erase();
        assertFalse(input.nudge(1, false));
        input.focus(1);
        assertFalse(input.nudge(1, true));
        assertTrue(input.bounds().isNone());
    }

    @Test
    void undoAndRedoRestoreBothCornersAndInvalidateDerivedGeometryOnlyForEdits() {
        var input = new WandCoordinateEditor(some(new BlockPoint(10, -20, 30)), some(new BlockPoint(-40, 50, -60)));
        var original = input.action();
        assertFalse(input.undo());
        assertFalse(input.redo());
        assertTrue(input.paste("1 2 3 4 5 6"));
        var pasted = input.action();
        assertTrue(input.nudge(10, true));
        var nudged = input.action();
        assertTrue(input.translate(1, -2, 3));
        var translated = input.action();
        assertTrue(input.resize(5));
        var resized = input.action();
        assertTrue(input.undo());
        assertEquals(translated, input.action());
        assertTrue(input.undo());
        assertEquals(nudged, input.action());
        assertTrue(input.undo());
        assertEquals(pasted, input.action());
        assertTrue(input.undo());
        assertEquals(original, input.action());
        assertFalse(input.undo());
        assertTrue(input.redo());
        assertEquals(pasted, input.action());
        var cached = input.action();
        assertTrue(input.paste("1 2 3 4 5 6"));
        assertSame(cached, input.action());
        assertFalse(input.paste("invalid"));
        input.moveToBoundary(false);
        assertSame(cached, input.action());
        assertTrue(input.redo());
        assertEquals(nudged, input.action());
        assertTrue(input.redo());
        assertEquals(translated, input.action());
        assertTrue(input.redo());
        assertEquals(resized, input.action());
        assertFalse(input.redo());
        assertTrue(input.undo());
        input.focus(0);
        input.type('-');
        assertTrue(input.action().isNone());
        assertFalse(input.redo());
        assertTrue(input.undo());
        assertEquals(translated, input.action());
        assertTrue(input.redo());
        assertTrue(input.action().isNone());
        assertTrue(input.selectedAll());
    }

    @Test
    void axisDragIsQuantizedFromOriginAndCommitsOnlyOneHistoryEntry() {
        var input = new WandCoordinateEditor(some(new BlockPoint(1, 2, 3)), some(new BlockPoint(4, 5, 6)));
        var initial = input.action();
        assertFalse(input.draggingAxis());
        assertFalse(input.dragAxis(10));
        assertFalse(input.endAxisDrag(true));
        assertFalse(input.beginAxisDrag(Double.NaN, WandCoordinateStep.FIVE, false, false));
        assertTrue(input.beginAxisDrag(100, WandCoordinateStep.FIVE, false, false));
        assertTrue(input.draggingAxis());
        assertFalse(input.beginAxisDrag(100, WandCoordinateStep.ONE, false, false));
        assertFalse(input.dragAxis(Double.POSITIVE_INFINITY));
        assertTrue(input.dragAxis(105.99));
        assertSame(initial, input.action());
        assertEquals("1", input.value(0));
        assertTrue(input.dragAxis(106));
        assertEquals("6", input.value(0));
        var shifted = input.action();
        assertTrue(input.dragAxis(111.99));
        assertSame(shifted, input.action());
        assertTrue(input.dragAxis(118));
        assertEquals("16", input.value(0));
        assertTrue(input.dragAxis(94));
        assertEquals("-4", input.value(0));
        assertTrue(input.dragAxis(100));
        assertEquals(initial, input.action());
        assertTrue(input.dragAxis(112));
        assertEquals("11", input.value(0));
        assertEquals("4", input.value(3));
        assertTrue(input.endAxisDrag(true));
        assertFalse(input.draggingAxis());
        assertTrue(input.undo());
        assertEquals(initial, input.action());
        assertFalse(input.undo());
        assertTrue(input.redo());
        assertEquals("11", input.value(0));
    }

    @Test
    void axisDragCancelsExactlyAndRejectsOverflowForEitherCorner() {
        var input = new WandCoordinateEditor(some(new BlockPoint(0, Integer.MAX_VALUE, Integer.MIN_VALUE)),
                some(new BlockPoint(Integer.MAX_VALUE, 0, 0)));
        assertTrue(input.paste("000"));
        var initial = input.action();
        assertTrue(input.beginAxisDrag(0, WandCoordinateStep.ONE, false, true));
        assertFalse(input.dragAxis(6)); // opposite overflow
        assertTrue(input.dragAxis(-6));
        assertEquals("-1", input.value(0));
        assertEquals("2147483646", input.value(3));
        assertTrue(input.dragAxis(0));
        assertEquals("000", input.value(0));
        assertEquals("2147483647", input.value(3));
        assertTrue(input.dragAxis(-12));
        assertTrue(input.endAxisDrag(false));
        assertEquals("000", input.value(0));
        assertEquals(initial, input.action());
        assertTrue(input.undo());
        assertEquals("0", input.value(0));
        assertTrue(input.redo());
        input.focus(1);
        assertTrue(input.beginAxisDrag(0, WandCoordinateStep.CHUNK, true, false));
        assertFalse(input.dragAxis(6));
        assertFalse(input.dragAxis(Double.MAX_VALUE));
        assertFalse(input.dragAxis(-Double.MAX_VALUE));
        assertTrue(input.dragAxis(-6));
        assertEquals("2147483487", input.value(1));
        assertTrue(input.endAxisDrag(false));
        assertEquals("2147483647", input.value(1));
        input.focus(2);
        assertTrue(input.beginAxisDrag(0, WandCoordinateStep.ONE, false, false));
        assertFalse(input.dragAxis(-6));
        assertTrue(input.endAxisDrag(true));
        input.focus(4);
        input.erase();
        assertFalse(input.beginAxisDrag(0, WandCoordinateStep.ONE, false, false));
        input.focus(1);
        assertFalse(input.beginAxisDrag(0, WandCoordinateStep.ONE, false, true));
        assertTrue(input.beginAxisDrag(0, WandCoordinateStep.ONE, false, false));
        assertTrue(input.endAxisDrag(false));
    }

    @Test
    void dragSubstepAndCancelledNoOpPreserveCachedGeometryAndRedo() {
        var input = new WandCoordinateEditor(some(new BlockPoint(1, 2, 3)),
                some(new BlockPoint(Integer.MIN_VALUE, 5, 6)));
        assertTrue(input.nudge(1, false));
        assertTrue(input.undo());
        var before = input.action();
        var bounds = input.bounds();
        assertTrue(input.beginAxisDrag(0, WandCoordinateStep.ONE, false, true));
        assertFalse(input.dragAxis(-6));
        assertTrue(input.dragAxis(-5.99));
        assertSame(before, input.action());
        assertSame(bounds, input.bounds());
        assertTrue(input.endAxisDrag(false));
        assertSame(before, input.action());
        assertSame(bounds, input.bounds());
        assertTrue(input.redo());
        assertEquals("2", input.value(0));
        assertTrue(input.undo());
        assertTrue(input.beginAxisDrag(0, WandCoordinateStep.ONE, false, false));
        assertTrue(input.dragAxis(6));
        assertTrue(input.dragAxis(0));
        assertTrue(input.endAxisDrag(true));
        assertTrue(input.redo());
        assertEquals("2", input.value(0));
    }

    @Test
    void captureUpdatesExactlyOneCornerAndSupportsIncompleteDrafts() {
        var input = new WandCoordinateEditor(none(), none());
        assertFalse(input.capture(none(), -64, 319));
        assertFalse(input.capture(some(new BlockPoint(0, -65, 0)), -64, 319));
        assertFalse(input.capture(some(new BlockPoint(29_999_985, 0, 0)), -64, 319));
        assertFalse(input.undo());
        var first = new BlockPoint(-20, 64, 30);
        var second = new BlockPoint(40, 100, -60);
        input.focus(1);
        assertTrue(input.capture(some(first), -64, 319));
        assertEquals("-20", input.value(0));
        assertEquals("64", input.value(1));
        assertEquals("30", input.value(2));
        assertEquals("", input.value(3));
        assertTrue(input.action().isNone());
        input.focus(5);
        assertTrue(input.capture(some(second), -64, 319));
        assertEquals(some(new WandUiAction.Coordinates(first, second)), input.action());
        assertTrue(input.selectedAll());
        var cached = input.action();
        assertTrue(input.capture(some(second), -64, 319));
        assertSame(cached, input.action());
        assertTrue(input.undo());
        assertEquals("", input.value(3));
        assertEquals("-20", input.value(0));
        assertTrue(input.redo());
        assertEquals(cached, input.action());
    }

    @Test
    void wheelMovesHoveredAxisWithBoundedSignedStepsAndAtomicUndo() {
        var first = new BlockPoint(1, 2, 3);
        var second = new BlockPoint(4, 5, 6);
        var input = new WandCoordinateEditor(some(first), some(second));
        var original = input.action();
        for (int field : new int[]{-1, 6, Integer.MAX_VALUE}) {
            assertFalse(input.scrollAxis(field, 1, WandCoordinateStep.TEN, false, false));
        }
        for (double vertical : new double[]{0, -0.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertFalse(input.scrollAxis(1, vertical, WandCoordinateStep.TEN, false, false));
        }
        assertSame(original, input.action());
        assertEquals(0, input.focus());
        assertFalse(input.undo());
        assertTrue(input.scrollAxis(4, 0.1, WandCoordinateStep.FIVE, false, false));
        assertEquals(4, input.focus());
        assertEquals("10", input.value(4));
        assertEquals("2", input.value(1));
        assertTrue(input.scrollAxis(4, -Double.MAX_VALUE, WandCoordinateStep.CHUNK, true, true));
        assertEquals("-150", input.value(4));
        assertEquals("-158", input.value(1));
        assertTrue(input.undo());
        assertEquals("10", input.value(4));
        assertEquals("2", input.value(1));
        assertTrue(input.undo());
        assertEquals(original, input.action());
        input.focus(0);
        assertTrue(input.paste("2147483647"));
        var extreme = input.action();
        assertFalse(input.scrollAxis(0, 1, WandCoordinateStep.ONE, false, true));
        assertSame(extreme, input.action());
    }

    private static SpatialAxisManipulator.Ray worldRay(double x, double y, double z, double dx, double dy, double dz) {
        return new SpatialAxisManipulator.Ray(
                new SpatialAxisManipulator.Vector(x, y, z),
                new SpatialAxisManipulator.Vector(dx, dy, dz));
    }

    @Test
    void worldRayGestureSnapsFromOriginalAnchorAndCommitsSingleUndo() {
        var input = new WandCoordinateEditor(some(new BlockPoint(0, 0, 0)), some(new BlockPoint(10, 10, 10)));
        var original = input.action();
        assertFalse(input.dragWorld(worldRay(1.5, 0.5, 5, 0, 0, -1)));
        assertFalse(input.beginWorldDrag(worldRay(5, 5, 5, 0, 0, -1), WandCoordinateStep.FIVE, false, false));
        assertTrue(input.beginWorldDrag(worldRay(1.5, 0.5, 5, 0, 0, -1), WandCoordinateStep.FIVE, false, true));
        assertFalse(input.beginWorldDrag(worldRay(1.5, 0.5, 5, 0, 0, -1), WandCoordinateStep.ONE, false, false));
        assertTrue(input.dragWorld(worldRay(5.5, 0.5, 5, 0, 0, -1)));
        assertSame(original, input.action());
        assertTrue(input.dragWorld(worldRay(6.5, 0.5, 5, 0, 0, -1)));
        var moved = some(new WandUiAction.Coordinates(new BlockPoint(5, 0, 0), new BlockPoint(15, 10, 10)));
        assertEquals(moved, input.action());
        assertFalse(input.dragWorld(worldRay(6.5, 0.5, 5, 1, 0, 0)));
        assertEquals(moved, input.action());
        assertTrue(input.dragWorld(worldRay(11.5, 0.5, 5, 0, 0, -1)));
        assertEquals("10", input.value(0));
        assertTrue(input.endAxisDrag(true));
        assertTrue(input.undo());
        assertEquals(original, input.action());
        assertFalse(input.undo());
        assertFalse(input.dragWorld(worldRay(1.5, 0.5, 5, 0, 0, -1)));
    }

    @Test
    void worldZGestureUsesDistinctParsedCornersAndPreservesExactCancellation() {
        var input = new WandCoordinateEditor(some(new BlockPoint(3, 5, 7)), some(new BlockPoint(-11, 13, -17)));
        input.focus(2);
        assertTrue(input.paste("007"));
        var original = input.action();
        assertTrue(input.beginWorldDrag(worldRay(20, 5.5, 8.5, -1, 0, 0),
                WandCoordinateStep.ONE, false, true));
        assertEquals(2, input.focus());
        assertTrue(input.dragWorld(worldRay(20, 5.5, 11.5, -1, 0, 0)));
        assertEquals(some(new WandUiAction.Coordinates(new BlockPoint(3, 5, 10),
                new BlockPoint(-11, 13, -14))), input.action());
        assertTrue(input.endAxisDrag(false));
        assertEquals(original, input.action());
        assertEquals("007", input.value(2));
        assertEquals("-17", input.value(5));
        input.focus(5);
        assertTrue(input.beginWorldDrag(worldRay(20, 13.5, -15.5, -1, 0, 0),
                WandCoordinateStep.ONE, false, false));
        assertEquals(5, input.focus());
        assertTrue(input.dragWorld(worldRay(20, 13.5, -18.5, -1, 0, 0)));
        assertEquals(some(new WandUiAction.Coordinates(new BlockPoint(3, 5, 7),
                new BlockPoint(-11, 13, -20))), input.action());
        assertTrue(input.endAxisDrag(true));
        assertTrue(input.undo());
        assertEquals(original, input.action());
        assertEquals("007", input.value(2));
    }

    @Test
    void distantWorldHandleKeepsOneBlockSnapIndependentOfVisualScale() {
        var input = new WandCoordinateEditor(some(new BlockPoint(0, 0, 0)), some(new BlockPoint(10, 10, 10)));
        var original = input.action();
        var start = worldRay(5.5, 0.5, 60, 0, 0, -1);
        assertFalse(input.beginWorldDrag(start, WandCoordinateStep.ONE, false, false));
        assertTrue(input.beginWorldDrag(start, WandCoordinateStep.ONE, false, false,
                SpatialAxisManipulator.GuideScale.FAR));
        assertTrue(input.dragWorld(worldRay(6.5, 0.5, 60, 0, 0, -1)));
        assertEquals("1", input.value(0));
        assertTrue(input.endAxisDrag(true));
        assertTrue(input.undo());
        assertEquals(original, input.action());
    }

    @Test
    void screenAndWorldGestureUnitsNeverMix() {
        var input = new WandCoordinateEditor(some(new BlockPoint(0, 0, 0)), some(new BlockPoint(10, 10, 10)));
        var original = input.action();
        var start = worldRay(1.5, 0.5, 5, 0, 0, -1);
        var move = worldRay(3.5, 0.5, 5, 0, 0, -1);
        assertFalse(input.draggingWorld());
        assertTrue(input.beginAxisDrag(100, WandCoordinateStep.ONE, false, false));
        assertFalse(input.draggingWorld());
        assertFalse(input.dragWorld(move));
        assertTrue(input.dragAxis(112));
        assertEquals("2", input.value(0));
        assertTrue(input.endAxisDrag(false));
        assertEquals(original, input.action());
        assertTrue(input.beginWorldDrag(start, WandCoordinateStep.ONE, false, false));
        assertTrue(input.draggingWorld());
        assertFalse(input.dragAxis(112));
        assertEquals(original, input.action());
        assertTrue(input.dragWorld(move));
        assertEquals("2", input.value(0));
        assertTrue(input.endAxisDrag(false));
        assertFalse(input.draggingWorld());
        assertFalse(input.draggingAxis());
        assertEquals(original, input.action());
        assertFalse(input.dragWorld(move));
        assertFalse(input.dragAxis(112));
    }

    @Test
    void worldRaySelectsAxisOnSecondPointAndCancelsExactly() {
        var input = new WandCoordinateEditor(some(new BlockPoint(0, 0, 0)), some(new BlockPoint(10, 10, 10)));
        input.focus(3);
        assertTrue(input.paste("010"));
        var original = input.action();
        assertTrue(input.beginWorldDrag(worldRay(10.5, 11.5, 20, 0, 0, -1), WandCoordinateStep.ONE, true, false));
        assertEquals(4, input.focus());
        assertTrue(input.dragWorld(worldRay(10.5, -8.5, 20, 0, 0, -1)));
        assertEquals("-10", input.value(4));
        assertEquals("0", input.value(1));
        assertTrue(input.endAxisDrag(false));
        assertEquals(original, input.action());
        assertEquals("010", input.value(3));
        input.focus(4);
        input.erase();
        assertFalse(input.beginWorldDrag(worldRay(10.5, 11.5, 20, 0, 0, -1), WandCoordinateStep.ONE, false, false));
    }

    @Test
    void exactDimensionsKeepOppositeCornerAndUndoAllAxesTogether() {
        var input = new WandCoordinateEditor(some(new BlockPoint(10, -20, 30)), some(new BlockPoint(-40, 50, -60)));
        var original = input.action();
        assertTrue(input.paste("size 21 16 31"));
        var changed = some(new WandUiAction.Coordinates(new BlockPoint(-20, 35, -30), new BlockPoint(-40, 50, -60)));
        assertEquals(changed, input.action());
        assertEquals(21L * 16 * 31, input.bounds().toOptional().orElseThrow().volume());
        assertTrue(input.undo());
        assertEquals(original, input.action());
        assertTrue(input.redo());
        assertEquals(changed, input.action());
        var cached = input.action();
        assertTrue(input.resizeTo(21, 16, 31));
        assertSame(cached, input.action());
        input.focus(4);
        assertTrue(input.resizeTo(2, 1, 4));
        assertEquals(some(new WandUiAction.Coordinates(new BlockPoint(-20, 35, -30), new BlockPoint(-21, 35, -33))), input.action());
        assertTrue(input.paste("size 2 3 4"));
        assertEquals("37", input.value(4));
        assertTrue(input.undo());
        assertEquals("35", input.value(4));
        input.focus(1);
        assertTrue(input.resizeTo(2, 3, 4));
        assertEquals("33", input.value(1));
    }

    @Test
    void exactSizeRejectsInvalidInputAndOverflowWithoutChangingHistory() {
        var input = new WandCoordinateEditor(some(new BlockPoint(0, 0, 0)), some(new BlockPoint(1, 1, 1)));
        assertTrue(input.paste("000"));
        var original = input.action();
        assertTrue(input.resizeTo(2, 2, 2));
        assertSame(original, input.action());
        assertEquals("000", input.value(0));
        for (String invalid : new String[]{"size 0 1 1", "size -1 1 1", "size +1 1 1",
                "size 1 x 1", "size 1 / 1", "size 1 1 4294967297", "size 1 1 99999999999",
                "size,1,1,", "size 1 1 4294967296", "size 1 1 2147483651"}) {
            assertFalse(input.paste(invalid), invalid);
            assertSame(original, input.action());
        }
        assertFalse(input.resizeTo(Long.MIN_VALUE, 1, 1));
        assertFalse(input.resizeTo(1, Long.MAX_VALUE, 1));
        assertSame(original, input.action());
        assertTrue(input.undo());
        assertEquals("0", input.value(0));
        assertTrue(input.redo());
        input.focus(5);
        assertFalse(input.resizeTo(1, 1, 4294967296L));
        input.erase();
        var incomplete = input.action();
        assertFalse(input.resizeTo(1, 1, 1));
        input.focus(2);
        assertFalse(input.resizeTo(1, 1, 1));
        assertSame(incomplete, input.action());
    }

    @Test
    void exactSizeSupportsFullSignedExtentWithoutVolumeOverflow() {
        var input = new WandCoordinateEditor(some(new BlockPoint(Integer.MIN_VALUE, 0, 0)),
                some(new BlockPoint(Integer.MAX_VALUE, 0, 0)));
        assertTrue(input.paste("size 4294967296 1 1"));
        assertEquals(4294967296L, input.bounds().toOptional().orElseThrow().volume());
        assertTrue(input.resizeTo(1, 1, 1));
        assertEquals("2147483647", input.value(0));
        assertTrue(input.resizeTo(4294967296L, 1, 1));
        assertEquals("-2147483648", input.value(0));
        input.focus(3);
        assertTrue(input.resizeTo(1, 1, 1));
        assertTrue(input.resizeTo(4294967296L, 1, 1));
        assertEquals("2147483647", input.value(3));
        assertFalse(input.resizeTo(4294967296L, 4294967296L, 1));
    }

    @Test
    void copyBothCornersRoundTripsSignedTextAndRejectsIncompleteForm() {
        var input = new WandCoordinateEditor(some(new BlockPoint(-10, 0, 7)), some(new BlockPoint(9, -64, 42)));
        assertEquals(some("-10 0 7 9 -64 42"), input.copyCoordinates());
        var other = new WandCoordinateEditor(none(), none());
        assertTrue(other.copyCoordinates().isNone());
        assertTrue(other.paste(input.copyCoordinates().toOptional().orElseThrow()));
        assertEquals(input.action(), other.action());
        input.focus(5);
        input.erase();
        assertTrue(input.copyCoordinates().isNone());
    }

    @Test
    void randomizedExactExtentsPreserveAnchorAcrossOrientations() {
        var random = new java.util.Random(0x513E);
        for (int i = 0; i < 512; i++) {
            var a = new BlockPoint(random.nextInt(21)-10, random.nextInt(21)-10, random.nextInt(21)-10);
            var b = new BlockPoint(random.nextInt(21)-10, random.nextInt(21)-10, random.nextInt(21)-10);
            var input = new WandCoordinateEditor(some(a), some(b));
            boolean second = random.nextBoolean();
            input.focus(second ? 5 : 1);
            long x = random.nextInt(64)+1, y = random.nextInt(64)+1, z = random.nextInt(64)+1;
            var old = input.action();
            assertTrue(input.resizeTo(x, y, z));
            var changed = input.action().toOptional().orElseThrow();
            assertEquals(second ? a : b, second ? changed.first() : changed.second());
            var bounds = input.bounds().toOptional().orElseThrow();
            assertEquals(x, (long) bounds.max().x() - bounds.min().x() + 1);
            assertEquals(y, (long) bounds.max().y() - bounds.min().y() + 1);
            assertEquals(z, (long) bounds.max().z() - bounds.min().z() + 1);
            if (!old.equals(input.action())) {
                assertTrue(input.undo());
                assertEquals(old, input.action());
            }
        }
    }

    @Test
    void resizeUsesInclusiveExtentAndAnchorsOppositeLogicalCorner() {
        var input = new WandCoordinateEditor(some(new BlockPoint(10, -20, 30)), some(new BlockPoint(-40, 50, -60)));
        var original = input.action();
        assertTrue(input.resize(0));
        assertSame(original, input.action());
        assertTrue(input.resize(5));
        assertEquals("15", input.value(0));
        assertEquals("-40", input.value(3));
        assertTrue(input.resize(-55));
        assertEquals("-40", input.value(0));
        var singleton = input.action();
        assertFalse(input.resize(-1));
        assertSame(singleton, input.action());
        assertTrue(input.resize(1));
        assertEquals("-41", input.value(0));
        assertEquals("-40", input.value(3));
        input.focus(3);
        assertTrue(input.resize(-1));
        assertEquals("-41", input.value(3));
        assertTrue(input.resize(1));
        assertEquals("-40", input.value(3));
        input.focus(1);
        assertTrue(input.resize(5));
        assertEquals("-25", input.value(1));
        assertEquals("50", input.value(4));
        input.focus(4);
        assertTrue(input.resize(5));
        assertEquals("55", input.value(4));
        input.focus(2);
        input.erase();
        var incomplete = input.action();
        assertFalse(input.resize(1));
        input.focus(5);
        assertFalse(input.resize(1));
        assertSame(incomplete, input.action());
    }

    @Test
    void resizingRejectsOverflowAndHandlesFullSignedDistance() {
        var input = new WandCoordinateEditor(some(new BlockPoint(Integer.MIN_VALUE, 0, 0)),
                some(new BlockPoint(Integer.MAX_VALUE, 0, 0)));
        var before = input.action();
        assertFalse(input.resize(1));
        input.focus(3);
        assertFalse(input.resize(1));
        assertSame(before, input.action());
        assertTrue(input.resize(-1));
        assertEquals("2147483646", input.value(3));
        input.focus(0);
        assertTrue(input.resize(-1));
        assertEquals("-2147483647", input.value(0));
        assertTrue(input.resize(1));
        assertEquals("-2147483648", input.value(0));
        input.focus(3);
        assertTrue(input.resize(1));
        assertEquals("2147483647", input.value(3));
        assertEquals(before, input.action());
    }

    @Test
    void randomizedResizePreservesOtherAxesAndReversesWithoutCrossing() {
        var random = new java.util.Random(91273L);
        for (int i = 0; i < 512; i++) {
            int[] first = {random.nextInt(2001)-1000, random.nextInt(2001)-1000, random.nextInt(2001)-1000};
            int[] second = {random.nextInt(2001)-1000, random.nextInt(2001)-1000, random.nextInt(2001)-1000};
            var input = new WandCoordinateEditor(some(new BlockPoint(first[0], first[1], first[2])),
                    some(new BlockPoint(second[0], second[1], second[2])));
            var original = input.action();
            int focus = random.nextInt(WandCoordinateEditor.FIELDS);
            int axis = focus % WandCoordinateEditor.AXES;
            int[] moving = focus < WandCoordinateEditor.AXES ? first : second;
            int[] fixed = focus < WandCoordinateEditor.AXES ? second : first;
            int direction = moving[axis] > fixed[axis] || (moving[axis] == fixed[axis]
                    && focus >= WandCoordinateEditor.AXES) ? 1 : -1;
            int growth = random.nextInt(64) + 1;
            input.focus(focus);
            assertTrue(input.resize(growth));
            moving[axis] += direction * growth;
            assertEquals(some(new WandUiAction.Coordinates(new BlockPoint(first[0], first[1], first[2]),
                    new BlockPoint(second[0], second[1], second[2]))), input.action());
            assertTrue(input.resize(-growth));
            assertEquals(original, input.action());
        }
    }

    @Test
    void seededTranslationsKeepExtentAndLogicalOppositeCorner() {
        var random = new java.util.Random(6283L);
        for (int i = 0; i < 512; i++) {
            var first = new BlockPoint(random.nextInt(2001) - 1000, random.nextInt(2001) - 1000,
                    random.nextInt(2001) - 1000);
            var second = new BlockPoint(random.nextInt(2001) - 1000, random.nextInt(2001) - 1000,
                    random.nextInt(2001) - 1000);
            var input = new WandCoordinateEditor(some(first), some(second));
            int axis = random.nextInt(WandCoordinateEditor.AXES);
            input.focus(axis + (random.nextBoolean() ? 0 : WandCoordinateEditor.AXES));
            var original = input.action();
            long volume = input.bounds().toOptional().orElseThrow().volume();
            int delta = random.nextInt(201) - 100;
            assertTrue(input.nudge(delta, true));
            assertEquals(volume, input.bounds().toOptional().orElseThrow().volume());
            assertTrue(input.nudge(-delta, true));
            assertEquals(original, input.action());
        }
    }

    @Test
    void relativeClipboardUsesCurrentFieldsAndIsAtomic() {
        var input = new WandCoordinateEditor(some(new BlockPoint(10, -20, 30)), some(new BlockPoint(-40, 50, -60)));
        assertTrue(input.paste("~5 ~-10 ~"));
        assertEquals(some(new WandUiAction.Coordinates(new BlockPoint(15, -30, 30), new BlockPoint(-40, 50, -60))), input.action());
        input.focus(4);
        assertTrue(input.paste("~2"));
        assertEquals("52", input.value(4));
        assertTrue(input.paste("1 ~-2 3 ~ ~10 -6"));
        var before = input.action();
        assertEquals(some(new WandUiAction.Coordinates(new BlockPoint(1, -32, 3), new BlockPoint(-40, 62, -6))), before);
        for (String invalid : new String[]{"~2147483647", "~000000000000", "~x", "1 2 ~-", "1 2 3 4 5 ~-2147483648"}) {
            assertFalse(input.paste(invalid), invalid);
            assertSame(before, input.action());
        }
        input.focus(0);
        input.erase();
        var incomplete = input.action();
        assertFalse(input.paste("~"));
        assertSame(incomplete, input.action());
        assertTrue(input.paste("9"));
        assertTrue(input.paste("~0"));
        assertEquals("9", input.value(0));
    }

    @Test
    void vectorTranslationIsAtomicAcrossAllSixCoordinates() {
        var first = new BlockPoint(10, -20, 30);
        var second = new BlockPoint(-40, 50, -60);
        var input = new WandCoordinateEditor(some(first), some(second));
        var original = input.action();
        assertTrue(input.translate(0, 0, 0));
        assertSame(original, input.action());
        assertTrue(input.pasteTranslation("5, -10; 20"));
        assertEquals(some(new WandUiAction.Coordinates(new BlockPoint(15, -30, 50),
                new BlockPoint(-35, 40, -40))), input.action());
        assertTrue(input.translate(-5, 10, -20));
        assertEquals(original, input.action());
        var before = input.action();
        for (String invalid : new String[]{"", "1 2", "1 2 3 4", "1 x 3", "1 2 2147483648", "1 2 ~3", "9".repeat(257)}) {
            assertFalse(input.pasteTranslation(invalid), invalid);
            assertSame(before, input.action());
        }
        assertFalse(input.pasteTranslation(null));
        assertFalse(input.translate(Integer.MAX_VALUE, 0, 0));
        assertFalse(input.translate(Integer.MIN_VALUE, 0, 0));
        assertSame(before, input.action());
        input.focus(5);
        input.erase();
        assertFalse(input.translate(0, 0, 0));
        assertTrue(input.action().isNone());
    }

    @Test
    void seededVectorDisplacementsPreserveVolumeOrderAndReverseExactly() {
        var random = new java.util.Random(8971L);
        for (int i = 0; i < 512; i++) {
            var first = new BlockPoint(random.nextInt(2001) - 1000, random.nextInt(2001) - 1000, random.nextInt(2001) - 1000);
            var second = new BlockPoint(random.nextInt(2001) - 1000, random.nextInt(2001) - 1000, random.nextInt(2001) - 1000);
            var input = new WandCoordinateEditor(some(first), some(second));
            int x = random.nextInt(201) - 100, y = random.nextInt(201) - 100, z = random.nextInt(201) - 100;
            long volume = input.bounds().toOptional().orElseThrow().volume();
            assertTrue(input.translate(x, y, z));
            assertEquals(some(new WandUiAction.Coordinates(new BlockPoint(first.x()+x, first.y()+y, first.z()+z),
                    new BlockPoint(second.x()+x, second.y()+y, second.z()+z))), input.action());
            assertEquals(volume, input.bounds().toOptional().orElseThrow().volume());
            assertTrue(input.translate(-x, -y, -z));
            assertEquals(some(new WandUiAction.Coordinates(first, second)), input.action());
        }
    }

    @Test
    void prefillsAndRejectsOverflowIncludingNegativeLimit() {
        var first = new BlockPoint(Integer.MIN_VALUE, 0, Integer.MAX_VALUE);
        var second = new BlockPoint(3, 4, 5);
        var input = new WandCoordinateEditor(some(first), some(second));
        assertEquals(some(new WandUiAction.Coordinates(first, second)), input.action());
        assertSame(input.action(), input.action());
        for (char c : "2147483648".toCharArray()) input.type(c);
        assertTrue(input.action().isNone());
        input.focus(0);
        for (char c : "-2147483649".toCharArray()) input.type(c);
        input.type('9');
        assertEquals("-2147483649", input.value(0));
        assertTrue(input.action().isNone());
        input.focus(0);
        for (char c : "-2147483648".toCharArray()) input.type(c);
        assertTrue(input.action().isSome());
        assertThrows(NullPointerException.class, () -> new WandCoordinateEditor(null, none()));
        assertThrows(NullPointerException.class, () -> new WandCoordinateEditor(none(), null));
    }
}
