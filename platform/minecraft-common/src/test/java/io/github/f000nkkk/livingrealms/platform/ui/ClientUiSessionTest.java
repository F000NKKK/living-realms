package io.github.f000nkkk.livingrealms.platform.ui;

import io.github.f000nkkk.livingrealms.platform.spatial.RealmUiState;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmUiAction;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;

import java.util.List;
import java.util.UUID;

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
    private static final RealmUiAction VIEW = new RealmUiAction.Mode(RealmWandMode.VIEW);
    private static final RealmUiAction EDIT = new RealmUiAction.Mode(RealmWandMode.EDIT);

    private static RealmUiState snapshot(UUID ticket, NamespacedId world, RealmWandMode mode) {
        return new RealmUiState(ticket, world, mode, ROAD, List.of(ROAD), List.of(),
                none(), false, none(), none());
    }

    @Test
    void spendsTicketOnlyForAnAvailableActionAndWaitsForFreshState() {
        var client = new ClientUiSession<RealmUiAction, NamespacedId, RealmUiState>();
        assertEquals(none(), client.state());
        assertFalse(client.awaitingState());
        assertEquals(none(), client.takeRequest(VIEW));

        var first = snapshot(FIRST, WORLD, RealmWandMode.CREATE);
        client.accept(first, WORLD, true);
        assertEquals(some(first), client.state());
        assertEquals(none(), client.takeRequest(RealmUiAction.Simple.CREATE));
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
        var client = new ClientUiSession<RealmUiAction, NamespacedId, RealmUiState>();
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
        var trade = new ClientUiSession<TradeAction, Integer, TradeState>();
        var wand = new ClientUiSession<RealmUiAction, NamespacedId, RealmUiState>();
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
    void clearResetsPendingRequestAndNullContracts() {
        var client = new ClientUiSession<RealmUiAction, NamespacedId, RealmUiState>();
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
