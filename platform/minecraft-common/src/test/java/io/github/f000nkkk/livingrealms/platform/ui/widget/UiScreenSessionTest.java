package io.github.f000nkkk.livingrealms.platform.ui.widget;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import io.github.f000nkkk.livingrealms.platform.ui.UiAction;
import io.github.f000nkkk.livingrealms.platform.ui.UiState;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiGridLayout;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiButtonState;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class UiScreenSessionTest {

    private enum Action implements UiAction { BUY, SELL }

    private record State(UUID ticket, Integer context, List<Action> availableActions)
            implements UiState<Action, Integer> {}

    private static final State FIRST = new State(new UUID(0, 1), 17, List.of(Action.BUY));
    private static final State SECOND = new State(new UUID(0, 2), 17, List.of(Action.SELL));

    private static UiActionGrid<Action> grid(State state, int width, int height) {
        return new UiActionGrid<>(state.availableActions(),
                new UiGridLayout(width, height, state.availableActions().size(), 10, 10, 0));
    }

    @Test
    void cachesUntilTicketOrEitherViewportDimensionChanges() {
        var screen = new UiScreenSession<Action, Integer, State>();
        var builds = new AtomicInteger();
        Function<State, UiActionGrid<Action>> factory = state -> {
            builds.incrementAndGet();
            return grid(state, 20, 20);
        };
        assertFalse(screen.isOpen());
        assertEquals(none(), screen.synchronize(some(FIRST), 20, 20, true, factory));
        assertEquals(0, builds.get());
        screen.open();
        assertTrue(screen.isOpen());
        var first = screen.synchronize(some(FIRST), 20, 20, true, factory).toOptional().orElseThrow();
        assertEquals(FIRST.ticket(), first.ticket());
        assertEquals(20, first.viewportWidth());
        assertEquals(20, first.viewportHeight());
        assertTrue(first.input().press(0, 0));
        assertSame(first, screen.synchronize(some(FIRST), 20, 20, true, factory).toOptional().orElseThrow());
        assertEquals(1, builds.get());
        var resizedWidth = screen.synchronize(some(FIRST), 21, 20, true,
                state -> grid(state, 21, 20)).toOptional().orElseThrow();
        assertNotSame(first, resizedWidth);
        assertEquals(21, resizedWidth.viewportWidth());
        assertEquals(UiButtonState.DISABLED, first.input().visualState(0));
        assertEquals(none(), first.input().release(0, 0));
        var resizedHeight = screen.synchronize(some(FIRST), 21, 22, true,
                state -> grid(state, 21, 22)).toOptional().orElseThrow();
        assertNotSame(resizedWidth, resizedHeight);
        assertEquals(22, resizedHeight.viewportHeight());
        assertEquals(UiButtonState.DISABLED, resizedWidth.input().visualState(0));
        var second = screen.synchronize(some(SECOND), 21, 22, true,
                state -> grid(state, 21, 22)).toOptional().orElseThrow();
        assertNotSame(resizedHeight, second);
        assertEquals(SECOND.ticket(), second.ticket());
        assertTrue(second.input().press(0, 0));
        assertEquals(some(Action.SELL), second.input().release(0, 0));
    }

    @Test
    void suspendAndCloseCancelCaptureAndMissingStateDiscardsProjection() {
        var screen = new UiScreenSession<Action, Integer, State>();
        Function<State, UiActionGrid<Action>> factory = state -> grid(state, 20, 20);
        screen.open();
        var first = screen.synchronize(some(FIRST), 20, 20, true, factory).toOptional().orElseThrow();
        assertTrue(first.input().press(0, 0));
        screen.suspendInput();
        assertEquals(none(), first.input().release(0, 0));
        assertSame(first, screen.synchronize(some(FIRST), 20, 20, false, factory).toOptional().orElseThrow());
        assertEquals(UiButtonState.DISABLED, first.input().visualState(0));
        assertSame(first, screen.synchronize(some(FIRST), 20, 20, true, factory).toOptional().orElseThrow());
        assertTrue(first.input().press(0, 0));
        assertEquals(none(), screen.synchronize(none(), 20, 20, false, factory));
        assertEquals(none(), first.input().release(0, 0));
        var next = screen.synchronize(some(SECOND), 20, 20, true, factory).toOptional().orElseThrow();
        assertTrue(next.input().press(0, 0));
        screen.close();
        assertFalse(screen.isOpen());
        assertEquals(none(), next.input().release(0, 0));
        assertEquals(none(), screen.synchronize(some(SECOND), 20, 20, true, factory));
        screen.open();
        var reopened = screen.synchronize(some(SECOND), 20, 20, true, factory).toOptional().orElseThrow();
        assertNotSame(next, reopened);
        screen.open();
        assertEquals(UiButtonState.DISABLED, reopened.input().visualState(0));
        screen.close();
    }

    @Test
    void rejectsInvalidArgumentsAndAllowsRecoveryAfterFailedBuild() {
        var screen = new UiScreenSession<Action, Integer, State>();
        Function<State, UiActionGrid<Action>> factory = state -> grid(state, 20, 0);
        assertThrows(NullPointerException.class, () -> screen.synchronize(null, 20, 0, true, factory));
        assertThrows(NullPointerException.class, () -> screen.synchronize(some(FIRST), 20, 0, true, null));
        assertThrows(IllegalArgumentException.class, () -> screen.synchronize(some(FIRST), 0, 0, true, factory));
        assertThrows(IllegalArgumentException.class, () -> screen.synchronize(some(FIRST), 20, -1, true, factory));
        screen.open();
        assertThrows(NullPointerException.class,
                () -> screen.synchronize(some(FIRST), 20, 0, true, state -> null));
        assertTrue(screen.synchronize(some(FIRST), 20, 0, true, factory).isSome());
    }
}
