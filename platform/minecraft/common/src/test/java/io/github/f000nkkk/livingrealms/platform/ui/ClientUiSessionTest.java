package io.github.f000nkkk.livingrealms.platform.ui;

import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiState;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiAction;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;

import java.util.List;
import java.util.UUID;
import java.util.ArrayList;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ClientUiSessionTest {

    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId OTHER_WORLD = new NamespacedId("test", "other");
    private static final NamespacedId ROAD = new NamespacedId("test", "road");
    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final WandUiAction VIEW = new WandUiAction.Mode(RealmWandMode.VIEW);
    private static final WandUiAction EDIT = new WandUiAction.Mode(RealmWandMode.EDIT);

    private static WandUiState snapshot(UUID ticket, NamespacedId world, RealmWandMode mode) {
        return new WandUiState(ticket, world, mode, ROAD, List.of(ROAD), List.of(),
                none(), false, none(), none());
    }

    @Test
    void spendsTicketOnlyForAnAvailableActionAndWaitsForFreshState() {
        var client = new ClientUiSession<WandUiAction, NamespacedId, WandUiState>(3);
        assertEquals(none(), client.state());
        assertFalse(client.awaitingState());
        assertEquals(none(), client.takeRequest(VIEW));

        var first = snapshot(FIRST, WORLD, RealmWandMode.CREATE);
        client.accept(first, WORLD, true);
        assertEquals(some(first), client.state());
        assertEquals(none(), client.takeRequest(WandUiAction.Simple.CREATE));
        assertFalse(client.awaitingState());
        assertEquals(some(new UiRequest<>(FIRST, VIEW)), client.takeRequest(VIEW));
        assertTrue(client.awaitingState());
        assertEquals(some(first), client.state());
        assertEquals(none(), client.takeRequest(EDIT));
        client.accept(first, WORLD, true);
        assertTrue(client.awaitingState());
        assertEquals(none(), client.takeRequest(VIEW));

        var second = snapshot(SECOND, WORLD, RealmWandMode.VIEW);
        client.accept(second, WORLD, true);
        assertFalse(client.awaitingState());
        assertEquals(some(second), client.state());
        assertEquals(none(), client.takeRequest(VIEW));
        assertEquals(some(new UiRequest<>(SECOND, EDIT)), client.takeRequest(EDIT));
    }

    @Test
    void rejectsWrongWorldOrMissingWandAndClearsOnContextChange() {
        var client = new ClientUiSession<WandUiAction, NamespacedId, WandUiState>(3);
        var first = snapshot(FIRST, WORLD, RealmWandMode.CREATE);
        client.accept(first, OTHER_WORLD, true);
        assertEquals(none(), client.state());
        client.accept(first, WORLD, false);
        assertEquals(none(), client.state());
        client.accept(first, WORLD, true);
        client.validateContext(WORLD, true);
        assertEquals(some(first), client.state());

        client.takeRequest(VIEW);
        client.validateContext(OTHER_WORLD, true);
        assertEquals(none(), client.state());
        assertFalse(client.awaitingState());
        assertEquals(none(), client.takeRequest(EDIT));

        client.accept(first, WORLD, true);
        client.validateContext(WORLD, false);
        assertEquals(none(), client.state());
        client.accept(first, WORLD, true);
        client.accept(snapshot(SECOND, OTHER_WORLD, RealmWandMode.VIEW), WORLD, true);
        assertEquals(none(), client.state());
        client.accept(first, WORLD, true);
        client.accept(first, WORLD, false);
        assertEquals(none(), client.state());
    }

    private enum TradeAction implements UiAction { BUY, SELL }

    private record TradeState(UUID ticket, Integer context, List<TradeAction> availableActions)
            implements UiState<TradeAction, Integer> {}

    @Test
    void supportsIndependentNonSpatialUiContexts() {
        var trade = new ClientUiSession<TradeAction, Integer, TradeState>(3);
        var wand = new ClientUiSession<WandUiAction, NamespacedId, WandUiState>(3);
        var offer = new TradeState(FIRST, 17, List.of(TradeAction.BUY));
        trade.accept(offer, 17, true);
        wand.accept(snapshot(FIRST, WORLD, RealmWandMode.CREATE), WORLD, true);
        assertEquals(none(), trade.takeRequest(TradeAction.SELL));
        assertEquals(some(new UiRequest<>(FIRST, TradeAction.BUY)), trade.takeRequest(TradeAction.BUY));
        assertTrue(trade.awaitingState());
        assertFalse(wand.awaitingState());
        assertEquals(some(new UiRequest<>(FIRST, VIEW)), wand.takeRequest(VIEW));
        trade.validateContext(18, true);
        assertEquals(none(), trade.state());
        assertTrue(wand.awaitingState());
    }

    @Test
    void submitsOnlyOneAllowedRequestThroughTransport() {
        var client = new ClientUiSession<TradeAction, Integer, TradeState>(3);
        var requests = new ArrayList<UiRequest<TradeAction>>();
        var offer = new TradeState(FIRST, 17, List.of(TradeAction.BUY));
        assertFalse(client.submit(TradeAction.BUY, requests::add));
        client.accept(offer, 17, true);
        assertFalse(client.submit(TradeAction.SELL, requests::add));
        assertTrue(client.submit(TradeAction.BUY, requests::add));
        assertTrue(client.awaitingState());
        assertFalse(client.submit(TradeAction.BUY, requests::add));
        assertEquals(List.of(new UiRequest<>(FIRST, TradeAction.BUY)), requests);
        assertEquals(some(offer), client.state());
        client.accept(new TradeState(SECOND, 17, List.of(TradeAction.SELL)), 17, true);
        assertTrue(client.submit(TradeAction.SELL, requests::add));
        assertEquals(List.of(new UiRequest<>(FIRST, TradeAction.BUY),
                new UiRequest<>(SECOND, TradeAction.SELL)), requests);
    }

    @Test
    void transportRefusalOrExceptionDiscardsTicketWithoutRetry() {
        var client = new ClientUiSession<TradeAction, Integer, TradeState>(3);
        client.accept(new TradeState(FIRST, 17, List.of(TradeAction.BUY)), 17, true);
        assertFalse(client.submit(TradeAction.BUY, request -> false));
        assertEquals(none(), client.state());
        assertFalse(client.awaitingState());
        assertFalse(client.submit(TradeAction.BUY, request -> { throw new AssertionError(); }));

        client.accept(new TradeState(SECOND, 17, List.of(TradeAction.BUY)), 17, true);
        assertThrows(IllegalStateException.class, () -> client.submit(TradeAction.BUY, request -> {
            throw new IllegalStateException();
        }));
        assertEquals(none(), client.state());
        assertFalse(client.awaitingState());
        assertThrows(NullPointerException.class, () -> client.submit(TradeAction.BUY, null));
        assertThrows(NullPointerException.class, () -> client.submit(null, request -> true));
    }

    @Test
    void refusalAndFailureKeepSpentTicketUntilFreshSnapshot() {
        var client = new ClientUiSession<TradeAction, Integer, TradeState>(3);
        var offer = new TradeState(FIRST, 17, List.of(TradeAction.BUY));
        var refreshed = new TradeState(SECOND, 17, List.of(TradeAction.BUY));
        assertTrue(client.submitResult(TradeAction.BUY, request -> {
            throw new AssertionError();
        }).isErrAnd(e -> e == UiError.REQUEST_UNAVAILABLE));
        client.accept(offer, 17, true);
        assertTrue(client.submitResult(TradeAction.BUY, request ->
                io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err(UiError.REQUEST_TRANSPORT))
                .isErrAnd(e -> e == UiError.REQUEST_TRANSPORT));
        assertTrue(client.timedOut());
        client.accept(offer, 17, true);
        assertTrue(client.state().isNone());
        client.accept(refreshed, 17, true);
        assertTrue(client.submitResult(TradeAction.BUY, request ->
                io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok(
                        io.github.f000nkkk.livingrealms.foundation.types.Unit.INSTANCE)).isOk());
        assertTrue(client.awaitingState());
        client.clear();
        client.accept(offer, 17, true);
        assertFalse(client.submit(TradeAction.BUY, request -> false));
        client.accept(offer, 17, true);
        assertTrue(client.state().isNone());
        client.accept(refreshed, 17, true);
        assertThrows(IllegalStateException.class, () -> client.submitResult(TradeAction.BUY, request -> {
            throw new IllegalStateException();
        }));
        client.accept(refreshed, 17, true);
        assertTrue(client.state().isNone());
    }

    @Test
    void timesOutAtExactBoundaryAndNeverReusesExpiredTicket() {
        var client = new ClientUiSession<TradeAction, Integer, TradeState>(3);
        var offer = new TradeState(FIRST, 17, List.of(TradeAction.BUY));
        client.accept(offer, 17, true);
        for (int tick = 0; tick < 4; tick++) {
            client.advanceTick();
        }
        assertFalse(client.timedOut());
        assertTrue(client.submit(TradeAction.BUY, request -> true));
        for (int tick = 0; tick < 2; tick++) {
            client.advanceTick();
            assertTrue(client.awaitingState());
            assertFalse(client.timedOut());
            assertEquals(some(offer), client.state());
        }
        client.advanceTick();
        assertTrue(client.timedOut());
        assertFalse(client.awaitingState());
        assertEquals(none(), client.state());
        assertFalse(client.submit(TradeAction.BUY, request -> { throw new AssertionError(); }));
        client.advanceTick();
        client.accept(offer, 17, true);
        assertTrue(client.timedOut());
        assertEquals(none(), client.state());

        var refreshed = new TradeState(SECOND, 17, List.of(TradeAction.BUY));
        client.accept(refreshed, 17, true);
        assertFalse(client.timedOut());
        assertEquals(some(refreshed), client.state());
        assertTrue(client.submit(TradeAction.BUY, request -> true));
        client.advanceTick();
        assertTrue(client.awaitingState());
        client.advanceTick();
        assertTrue(client.awaitingState());
        client.advanceTick();
        assertTrue(client.timedOut());
        client.validateContext(18, true);
        assertFalse(client.timedOut());
        assertEquals(none(), client.state());
    }

    @Test
    void resetsTimeoutOnFreshStateAndExplicitClear() {
        assertThrows(IllegalArgumentException.class,
                () -> new ClientUiSession<TradeAction, Integer, TradeState>(0));
        assertThrows(IllegalArgumentException.class,
                () -> new ClientUiSession<TradeAction, Integer, TradeState>(-1));
        var client = new ClientUiSession<TradeAction, Integer, TradeState>(2);
        var offer = new TradeState(FIRST, 17, List.of(TradeAction.BUY));
        client.accept(offer, 17, true);
        client.takeRequest(TradeAction.BUY);
        client.advanceTick();
        client.accept(new TradeState(SECOND, 17, List.of(TradeAction.BUY)), 17, true);
        client.takeRequest(TradeAction.BUY);
        client.advanceTick();
        assertTrue(client.awaitingState());
        client.advanceTick();
        assertTrue(client.timedOut());
        client.clear();
        assertFalse(client.timedOut());
        assertFalse(client.awaitingState());
        client.accept(offer, 17, true);
        client.takeRequest(TradeAction.BUY);
        client.advanceTick();
        assertTrue(client.awaitingState());
    }

    @Test
    void readOnlyRecoveryCannotReuseTheDisplayedTicket() {
        var client = new ClientUiSession<TradeAction, Integer, TradeState>(3);
        var offer = new TradeState(FIRST, 17, List.of(TradeAction.BUY));
        client.accept(offer, 17, true);
        client.expireSnapshot();
        assertTrue(client.timedOut());
        assertFalse(client.awaitingState());
        assertEquals(none(), client.state());
        assertEquals(none(), client.takeRequest(TradeAction.BUY));
        client.accept(offer, 17, true);
        assertTrue(client.timedOut());
        client.accept(new TradeState(SECOND, 17, List.of(TradeAction.BUY)), 17, true);
        assertFalse(client.timedOut());
        assertEquals(some(new UiRequest<>(SECOND, TradeAction.BUY)), client.takeRequest(TradeAction.BUY));
    }

    @Test
    void clearResetsPendingRequestAndNullContracts() {
        var client = new ClientUiSession<WandUiAction, NamespacedId, WandUiState>(3);
        var first = snapshot(FIRST, WORLD, RealmWandMode.CREATE);
        client.accept(first, WORLD, true);
        client.takeRequest(VIEW);
        client.clear();
        assertEquals(none(), client.state());
        assertFalse(client.awaitingState());
        assertEquals(none(), client.takeRequest(VIEW));
        assertThrows(NullPointerException.class, () -> client.accept(null, WORLD, true));
        assertThrows(NullPointerException.class, () -> client.accept(first, null, true));
        assertThrows(NullPointerException.class, () -> client.validateContext(null, true));
        assertThrows(NullPointerException.class, () -> client.takeRequest(null));
    }
}
