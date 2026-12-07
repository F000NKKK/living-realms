package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import java.util.UUID;
import java.util.function.Predicate;
import io.github.f000nkkk.livingrealms.platform.ui.UiRequest;
import static java.util.Objects.requireNonNull;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.RealmWandItem;
import io.github.f000nkkk.livingrealms.platform.ui.ClientUiSession;
import io.github.f000nkkk.livingrealms.platform.ui.UiActionFeedback;
import io.github.f000nkkk.livingrealms.platform.ui.UiFeedbackTracker;
import io.github.f000nkkk.livingrealms.platform.ui.UiReadinessRetry;
import io.github.f000nkkk.livingrealms.platform.ui.UiSnapshotRecovery;
import io.github.f000nkkk.livingrealms.platform.ui.theme.RealmUiThemes;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiTheme;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiAction;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiLayout;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiState;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiDelivery;
import io.github.f000nkkk.livingrealms.platform.ui.widget.UiScreenSession;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Physical-client wand state adapter; no game classes enter the common UI contracts. */
public final class WandClientUi {

    private static final int RESPONSE_TIMEOUT_TICKS = 100;
    private static final int READINESS_INTERVAL_TICKS = 100;
    private static final int SNAPSHOT_RENEWAL_TICKS = 1000;
    private static final int SNAPSHOT_RETRY_TICKS = 100;

    private final ClientUiSession<WandUiAction, NamespacedId, WandUiState> session =
            new ClientUiSession<>(RESPONSE_TIMEOUT_TICKS);

    private final UiScreenSession<WandUiAction, NamespacedId, WandUiState> screen =
            new UiScreenSession<>();

    private final UiFeedbackTracker feedback = new UiFeedbackTracker();
    private Option<UUID> subscription = none();
    private Option<NamespacedId> subscriptionDimension = none();
    private final UiSnapshotRecovery recovery = new UiSnapshotRecovery(SNAPSHOT_RENEWAL_TICKS, SNAPSHOT_RETRY_TICKS);
    private ClientPacketListener readinessConnection;
    private final UiReadinessRetry readiness = new UiReadinessRetry(READINESS_INTERVAL_TICKS);
    private final Predicate<UiRequest<WandUiAction>> sender;
    private final UiTheme theme;

    public WandClientUi(Predicate<UiRequest<WandUiAction>> sender) {
        this(sender, RealmUiThemes.DEFAULT);
    }

    public WandClientUi(Predicate<UiRequest<WandUiAction>> sender, UiTheme theme) {
        this.sender = requireNonNull(sender);
        this.theme = requireNonNull(theme);
    }

    public UiTheme theme() {
        return theme;
    }

    public Option<WandUiState> state() {
        return session.state();
    }

    public Option<UiActionFeedback> feedback() {
        return feedback.feedback();
    }

    public void openScreen() {
        screen.open();
    }

    public void closeScreen() {
        var closing = subscription;
        clear();
        // Closing is independent of the pending action ticket, and is never retried.
        closing.inspect(this::notifyClose);
    }

    private void notifyClose(UUID id) {
        try {
            sender.test(new UiRequest<>(id, WandUiAction.Simple.CLOSE));
        } catch (RuntimeException failure) {
            // Local removal must succeed even if the connection vanished.
            org.slf4j.LoggerFactory.getLogger(WandClientUi.class).debug("Cannot notify wand UI close", failure);
        }
    }

    /** Synchronize before rendering or handling input; never recreate a controller every frame. */
    public Option<UiScreenSession.View<WandUiAction>> screenProjection(int viewportWidth, int viewportHeight) {
        validateContext(Minecraft.getInstance());
        return screen.synchronize(state(), viewportWidth, viewportHeight, !awaitingState(),
                snapshot -> {
                    var input = new WandUiLayout(snapshot, viewportWidth, viewportHeight, theme.metrics()).interaction();
                    if (snapshot.deleteConfirmation()) {
                        input.moveFocus(true); // The first action is cancellation, never deletion.
                    }
                    return input;
                });
    }

    public boolean awaitingState() {
        return session.awaitingState();
    }

    public boolean timedOut() {
        return session.timedOut();
    }

    /** Recheck the live world and held item before spending the displayed ticket. */
    public boolean submit(UUID displayedTicket, WandUiAction action) {
        requireNonNull(displayedTicket);
        requireNonNull(action);
        validateContext(Minecraft.getInstance());
        if (!screen.isOpen() || !state().isSomeAnd(snapshot -> snapshot.ticket().equals(displayedTicket))) {
            return false;
        }
        try {
            return session.submit(action, request -> {
                feedback.begin(request.ticket());
                boolean sent = false;
                try {
                    sent = sender.test(request);
                    return sent;
                } finally {
                    if (!sent) {
                        feedback.clear();
                    }
                }
            });
        } finally {
            if (session.awaitingState() || state().isNone()) {
                screen.suspendInput();
            }
        }
    }

    public void accept(WandUiDelivery delivery) {
        var client = Minecraft.getInstance();
        if (readinessConnection == null || readinessConnection != client.getConnection()
                || !readiness.confirm()) {
            return;
        }
        boolean alreadyOpen = client.gui.screen() instanceof WandScreen && screen.isOpen();
        if (!delivery.open() && (!alreadyOpen || !subscription.isSomeAnd(delivery.session()::equals))) {
            return;
        }
        if (delivery.open() && !alreadyOpen && client.gui.screen() != null) {
            notifyClose(delivery.session());
            return;
        }
        context(client).filter(delivery.state().context()::equals).inspect(dimension -> {
            if (delivery.open()) {
                if (!subscription.isSomeAnd(delivery.session()::equals)) {
                    session.clear();
                    feedback.clear();
                    recovery.reset();
                }
                subscription = some(delivery.session());
                subscriptionDimension = some(dimension);
            }
            var previous = session.state();
            session.accept(delivery.state(), dimension, true);
            delivery.feedback().inspect(feedback::accept);
            if (!previous.equals(session.state())) {
                recovery.reset();
                screen.suspendInput();
            }
            if (!alreadyOpen && session.state().isSome()) {
                client.gui.setScreen(new WandScreen(this));
            }
        });
    }

    public void tick(Minecraft client) {
        announceReadiness(client);
        validateContext(client);
        session.advanceTick();
        if (screen.isOpen() && client.gui.screen() instanceof WandScreen) {
            subscription.inspect(id -> recovery.tick(session.awaitingState(), session.state().isNone(),
                    () -> requestRecovery(id)));
        }
        if (client.gui.screen() instanceof WandScreen && !screen.isOpen()) {
            client.gui.setScreen(null);
        }
    }

    private void requestRecovery(UUID id) {
        session.expireSnapshot();
        screen.suspendInput();
        try {
            sender.test(new UiRequest<>(id, WandUiAction.Simple.RECOVER));
        } catch (RuntimeException failure) {
            org.slf4j.LoggerFactory.getLogger(WandClientUi.class).debug("Cannot recover wand UI state", failure);
        }
    }

    /** Retry only the idempotent capability announcement, never a gameplay action. */
    private void announceReadiness(Minecraft client) {
        var connection = client.getConnection();
        if (readinessConnection != connection) {
            clear();
            readiness.reset();
            readinessConnection = connection;
        }
        if (connection == null || client.player == null) {
            return;
        }
        try {
            readiness.tick(() -> sender.test(new UiRequest<>(
                    WandUiAction.HELLO_TICKET, WandUiAction.Simple.HELLO)));
        } catch (RuntimeException failure) {
            org.slf4j.LoggerFactory.getLogger(WandClientUi.class).debug("Cannot announce wand UI readiness", failure);
        }
    }

    private void validateContext(Minecraft client) {
        context(client).match(dimension -> {
            if (subscriptionDimension.isSomeAnd(previous -> !previous.equals(dimension))) {
                clear();
            } else {
                session.validateContext(dimension, true);
            }
            return true;
        }, () -> {
            clear();
            return false;
        });
    }

    public void clear() {
        screen.close();
        session.clear();
        feedback.clear();
        subscription = none();
        subscriptionDimension = none();
        recovery.reset();
    }

    private static Option<NamespacedId> context(Minecraft client) {
        if (client.level == null || client.player == null || !RealmWandItem.holdingWand(client.player)) {
            return none();
        }
        return NamespacedId.parse(client.level.dimension().identifier().toString())
                .match(id -> some(id), error -> none());
    }
}
