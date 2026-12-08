package io.github.f000nkkk.livingrealms.platform.ui.render;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class UiBackdropRendererSessionTest {
    @Test
    void lazyAcquireReusesFrameAndCloseRevokesBeforeCleanup() {
        var session = new UiBackdropRendererSession<Object>();
        var frame = new Object();
        var acquired = session.acquire(() -> frame);
        assertTrue(acquired.isSomeAnd(value -> value == frame));
        assertSame(acquired, session.acquire(() -> { throw new AssertionError("duplicate allocation"); }));
        var released = new ArrayList<Object>();
        session.close(value -> {
            assertTrue(session.acquire(() -> { throw new AssertionError("reentrant allocation"); }).isNone());
            released.add(value);
        });
        session.close(value -> fail("duplicate cleanup"));
        assertTrue(session.acquire(() -> { throw new AssertionError("late allocation"); }).isNone());
        assertEquals(List.of(frame), released);
    }

    @Test
    void closingUnusedRendererDoesNotInstantiateOrReleaseFrame() {
        var session = new UiBackdropRendererSession<Object>();
        session.close(value -> fail("unallocated frame"));
        assertTrue(session.acquire(() -> { throw new AssertionError("late allocation"); }).isNone());
        session.close(value -> fail("duplicate cleanup"));
    }

    @Test
    void failedOrIncompleteCleanupDoesNotReopenRenderer() {
        var session = new UiBackdropRendererSession<Object>();
        var frame = new Object();
        session.acquire(() -> frame);
        var failure = new IllegalStateException("fixture");
        assertSame(failure, assertThrows(IllegalStateException.class, () -> session.close(value -> {
            assertSame(frame, value);
            throw failure;
        })));
        assertTrue(session.acquire(() -> { throw new AssertionError("replacement"); }).isNone());
        session.close(value -> fail("retry of uncertain cleanup"));

        var incomplete = new UiBackdropRendererSession<Object>();
        incomplete.acquire(() -> frame);
        incomplete.close(value -> assertSame(frame, value));
        assertTrue(incomplete.acquire(() -> { throw new AssertionError("replacement after timeout"); }).isNone());
    }

    @Test
    void invalidFactoryAndFailedConstructionDoNotPublishFrame() {
        var session = new UiBackdropRendererSession<Object>();
        assertThrows(NullPointerException.class, () -> session.acquire(null));
        assertThrows(NullPointerException.class, () -> session.acquire(() -> null));
        assertThrows(NullPointerException.class, () -> session.close(null));
        assertThrows(IllegalStateException.class, () -> session.acquire(() -> {
            throw new IllegalStateException("fixture");
        }));
        var frame = new Object();
        assertTrue(session.acquire(() -> frame).isSomeAnd(value -> value == frame));
        session.close(value -> assertSame(frame, value));
    }
}
