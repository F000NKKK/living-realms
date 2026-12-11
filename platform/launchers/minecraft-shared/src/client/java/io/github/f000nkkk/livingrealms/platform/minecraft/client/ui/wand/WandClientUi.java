package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import java.util.UUID;
import java.util.Map;
import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.foundation.logging.LogEvent;
import io.github.f000nkkk.livingrealms.foundation.logging.LogLevel;
import io.github.f000nkkk.livingrealms.foundation.logging.Logger;
import io.github.f000nkkk.livingrealms.platform.logging.Slf4jLoggerFactory;
import io.github.f000nkkk.livingrealms.platform.ui.UiError;
import java.util.function.Predicate;
import io.github.f000nkkk.livingrealms.platform.ui.UiRequest;
import static java.util.Objects.requireNonNull;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.RealmWandItem;
import io.github.f000nkkk.livingrealms.platform.ui.ClientUiSession;
import io.github.f000nkkk.livingrealms.platform.spatial.ClientSurveyDownload;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyViewControls;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmZoneTargets;
import io.github.f000nkkk.livingrealms.platform.ui.ClientPacketScope;
import io.github.f000nkkk.livingrealms.platform.ui.ClientDeliveryWatermark;
import io.github.f000nkkk.livingrealms.platform.ui.UiActionFeedback;
import io.github.f000nkkk.livingrealms.platform.ui.UiFeedbackTracker;
import io.github.f000nkkk.livingrealms.platform.ui.UiReadinessRetry;
import io.github.f000nkkk.livingrealms.platform.ui.UiSnapshotRecovery;
import io.github.f000nkkk.livingrealms.platform.ui.UiHudReacquisition;
import io.github.f000nkkk.livingrealms.platform.ui.theme.RealmUiThemes;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiTheme;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiMetrics;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandPanelLayout;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiHudPreferences;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiAction;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandHudControls;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiLayout;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiState;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiDelivery;
import io.github.f000nkkk.livingrealms.platform.ui.widget.UiScreenSession;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Physical-client wand state adapter; no game classes enter the common UI contracts. */
public final class WandClientUi {

    private static final NamespacedId LOG_CATEGORY = new NamespacedId(LivingRealmsCore.MOD_ID, "ui/wand_client");
    private static final Logger LOGGER = new Slf4jLoggerFactory().get(LOG_CATEGORY);
    private static final int RESPONSE_TIMEOUT_TICKS = 100;
    private static final int READINESS_INTERVAL_TICKS = 100;
    private static final int SNAPSHOT_RENEWAL_TICKS = 1000;
    private static final int SNAPSHOT_RETRY_TICKS = 100;
    private static final int HUD_OPEN_RETRY_TICKS = 12;
    private static final int HELD_ITEM_SETTLE_TICKS = 3;
    private static final int HUD_MISSING_LIMIT_TICKS = 40;

    private final ClientUiSession<WandUiAction, NamespacedId, WandUiState> session =
            new ClientUiSession<>(RESPONSE_TIMEOUT_TICKS);

    private final UiScreenSession<WandUiAction, NamespacedId, WandUiState> screen =
            new UiScreenSession<>();

    private final UiFeedbackTracker feedback = new UiFeedbackTracker();
    private final UiHudReacquisition reacquisition = new UiHudReacquisition(
            HELD_ITEM_SETTLE_TICKS, HUD_MISSING_LIMIT_TICKS);
    private Option<UUID> subscription = none();
    private Option<UUID> pendingHud = none();
    private Option<UUID> pendingAdvanced = none();
    private int advancedWaitingTicks;
    private boolean hud;
    private Option<NamespacedId> selectedHudLayer = none();
    private final UiSnapshotRecovery hudOpenRetry = new UiSnapshotRecovery(HUD_OPEN_RETRY_TICKS, HUD_OPEN_RETRY_TICKS);
    private Option<NamespacedId> subscriptionDimension = none();
    private final UiSnapshotRecovery recovery = new UiSnapshotRecovery(SNAPSHOT_RENEWAL_TICKS, SNAPSHOT_RETRY_TICKS);
    private ClientPacketListener readinessConnection;
    private final ClientDeliveryWatermark deliveryWatermark = new ClientDeliveryWatermark();
    private final UiReadinessRetry readiness = new UiReadinessRetry(READINESS_INTERVAL_TICKS);
    private final Predicate<UiRequest<WandUiAction>> sender;
    private final UiTheme theme;
    private final UiMetrics advancedMetrics;
    private Option<UiHudPreferences> hudPreferences = none();
    private record SurveyStatus(ClientSurveyDownload.Context context, ClientSurveyDownload.Status status) {}
    private Option<SurveyStatus> surveyStatus = none();
    private final SurveyViewControls surveyControls = new SurveyViewControls();

    public WandClientUi(Predicate<UiRequest<WandUiAction>> sender) {
        this(sender, RealmUiThemes.DEFAULT);
    }

    public WandClientUi(Predicate<UiRequest<WandUiAction>> sender, UiTheme theme) {
        this.sender = requireNonNull(sender);
        this.theme = requireNonNull(theme);
        this.advancedMetrics = WandPanelLayout.advancedMetrics(theme.metrics());
    }

    private static void reportTransportFailure(String message, RuntimeException failure) {
        LOGGER.log(LogLevel.DEBUG, () -> new LogEvent(LOG_CATEGORY, message,
                Map.of("error", UiError.REQUEST_TRANSPORT.descriptor().code().value()), none(), some(failure)));
    }

    /** Shared local settings for the HUD and its editor; independent of network scope. */
    UiHudPreferences hudPreferences() {
        return hudPreferences.unwrapOrElse(() -> {
            var loaded = WandHudConfig.load(Minecraft.getInstance().gameDirectory.toPath());
            hudPreferences = some(loaded);
            return loaded;
        });
    }

    Result<Unit, UiError> saveHudPreferences(UiHudPreferences next) {
        if (hudPreferences().equals(next)) {
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok();
        }
        return WandHudConfig.save(Minecraft.getInstance().gameDirectory.toPath(), next)
                .inspect(ignored -> hudPreferences = some(next));
    }

    UiMetrics advancedMetrics() { return advancedMetrics; }

    public UiTheme theme() {
        return theme;
    }

    public Option<WandUiState> state() {
        return session.state();
    }

    /** HUD state is never exposed while a separate Minecraft screen owns input. */
    public Option<WandUiState> hudState() {
        var client = Minecraft.getInstance();
        validateContext(client);
        return hud && client.gui.screen() == null && client.gui.overlay() == null ? state() : none();
    }

    /** Current visible HUD subscription, including temporary snapshot recovery. */
    public Option<UUID> hudScope() {
        var client = Minecraft.getInstance();
        validateContext(client);
        return hud && client.gui.screen() == null && client.gui.overlay() == null ? subscription : none();
    }

    /** Independent current HUD target, never inferred from survey packets. */
    public Option<ClientSurveyDownload.Context> surveyContext(Minecraft client) {
        validateContext(client);
        var listener = client.getConnection();
        if (listener == null || client.level == null || !hud || client.gui.screen() != null
                || client.gui.overlay() != null || awaitingState()) {
            return none();
        }
        return subscription.andThen(id -> state()
                .filter(snapshot -> snapshot.mode() == RealmWandMode.VIEW && !snapshot.deleteConfirmation())
                .andThen(snapshot -> snapshot.target().map(target -> new ClientSurveyDownload.Context(
                        listener.getConnection(), client.level, id,
                        new RealmZoneTargets.Target(target.id(), snapshot.dimension(), target.revision())))));
    }

    public boolean surveyEnabled() {
        return surveyControls.enabled();
    }

    public void toggleSurvey() {
        if (surveyControls.toggle(surveyContext(Minecraft.getInstance()))) {
            surveyStatus = none();
        }
    }

    public void requestSurveyRefresh() {
        surveyControls.requestRefresh(surveyContext(Minecraft.getInstance()));
    }

    public boolean consumeSurveyRefresh(Option<ClientSurveyDownload.Context> current) {
        return surveyControls.consumeRefresh(current);
    }

    /** Detached status only; no LRMS ownership enters the UI. */
    public void updateSurveyStatus(Option<ClientSurveyDownload.Context> current, ClientSurveyDownload.Status status) {
        surveyStatus = current.map(context -> new SurveyStatus(context, status));
    }

    public Option<ClientSurveyDownload.Status> surveyStatus() {
        var current = surveyContext(Minecraft.getInstance());
        return surveyStatus.filter(value -> current.isSomeAnd(value.context()::matches)).map(SurveyStatus::status);
    }

    public Option<WandUiState.Layer> selectedHudLayer(WandUiState snapshot) {
        return WandHudControls.currentLayer(snapshot, selectedHudLayer);
    }

    public void cycleHudLayer(boolean forward) {
        hudState().inspect(snapshot -> {
            selectedHudLayer = selectedHudLayer(snapshot).map(WandUiState.Layer::id);
            WandHudControls.cycleLayer(snapshot, selectedHudLayer, forward)
                    .inspect(id -> selectedHudLayer = some(id));
        });
    }

    public void toggleHudLayer() {
        hudState().inspect(snapshot -> WandHudControls.toggleLayer(snapshot, selectedHudLayer)
                .inspect(this::submitHud));
    }

    /** Explicit non-mutating transition from HUD to a separately authorized screen. */
    public void requestAdvanced() {
        if (awaitingState() || hudState().isNone()) {
            return;
        }
        var nonce = UUID.randomUUID();
        pendingAdvanced = some(nonce);
        advancedWaitingTicks = 0;
        try {
            if (!sender.test(new UiRequest<>(nonce, WandUiAction.Simple.ADVANCED_OPEN))) {
                pendingAdvanced = none();
            }
        } catch (RuntimeException failure) {
            pendingAdvanced = none();
            reportTransportFailure("Cannot open advanced wand screen", failure);
        }
    }

    public boolean submitHud(WandUiAction action) {
        requireNonNull(action);
        if (awaitingState() || !WandHudControls.allows(action)) {
            return false;
        }
        return hudState().isSomeAnd(snapshot -> submit(snapshot.ticket(), action));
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
        if (ClientPacketScope.matches(readinessConnection, Minecraft.getInstance().getConnection())) {
            closing.inspect(this::notifyClose);
        }
    }

    private void notifyClose(UUID id) {
        try {
            sender.test(new UiRequest<>(id, WandUiAction.Simple.CLOSE));
        } catch (RuntimeException failure) {
            // Local removal must succeed even if the connection vanished.
            reportTransportFailure("Cannot notify wand UI close", failure);
        }
    }

    /** Synchronize before rendering or handling input; never recreate a controller every frame. */
    public Option<UiScreenSession.View<WandUiAction>> screenProjection(int viewportWidth, int viewportHeight) {
        validateContext(Minecraft.getInstance());
        return screen.synchronize(state(), viewportWidth, viewportHeight, !awaitingState(),
                snapshot -> {
                    var input = WandUiLayout.advanced(snapshot, viewportWidth, viewportHeight, advancedMetrics).interaction();
                    if (snapshot.deleteConfirmation()) {
                        input.moveFocus(true); // The first action is cancellation, never deletion.
                    }
                    return input;
                });
    }

    public boolean awaitingState() {
        return pendingAdvanced.isSome() || session.awaitingState();
    }

    public boolean timedOut() {
        return session.timedOut();
    }

    /** Recheck the live world and held item before spending the displayed ticket. */
    public boolean submit(UUID displayedTicket, WandUiAction action) {
        requireNonNull(displayedTicket);
        requireNonNull(action);
        validateContext(Minecraft.getInstance());
        if ((!screen.isOpen() && !hud) || !state().isSomeAnd(snapshot -> snapshot.ticket().equals(displayedTicket))) {
            return false;
        }
        try {
            return session.submitResult(action, request -> {
                feedback.begin(request.ticket());
                boolean sent = false;
                try {
                    sent = sender.test(request);
                    return sent
                            ? io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok(
                                    io.github.f000nkkk.livingrealms.foundation.types.Unit.INSTANCE)
                            : io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err(
                                    io.github.f000nkkk.livingrealms.platform.ui.UiError.REQUEST_TRANSPORT);
                } catch (RuntimeException failure) {
                    // External transport is the exception boundary; never replay the spent ticket.
                    reportTransportFailure("Cannot submit wand UI action", failure);
                    return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err(
                            io.github.f000nkkk.livingrealms.platform.ui.UiError.REQUEST_TRANSPORT);
                } finally {
                    if (!sent) {
                        feedback.clear();
                    }
                }
            }).isOk();
        } finally {
            if (session.awaitingState() || state().isNone()) {
                screen.suspendInput();
            }
        }
    }

    public void accept(WandUiDelivery delivery) {
        var client = Minecraft.getInstance();
        if (!ClientPacketScope.matches(readinessConnection, client.getConnection())
                || !readiness.confirm() || !deliveryWatermark.accept(delivery.sequence())) {
            return;
        }
        validateContext(client);
        boolean alreadyOpen = client.gui.screen() instanceof WandScreen && screen.isOpen();
        if (delivery.kind() == WandUiDelivery.Kind.ADVANCED_OPEN
                && (!hud || client.gui.screen() != null || client.gui.overlay() != null
                    || !pendingAdvanced.isSomeAnd(delivery.session()::equals))) {
            // Do not revoke an already accepted screen on duplicate delivery.
            if (!subscription.isSomeAnd(delivery.session()::equals)) {
                notifyClose(delivery.session());
            }
            return;
        }
        if (delivery.kind() == WandUiDelivery.Kind.HUD_OPEN
                && (alreadyOpen || client.gui.screen() != null || client.gui.overlay() != null
                    || !pendingHud.isSomeAnd(delivery.session()::equals))) {
            if (!subscription.isSomeAnd(delivery.session()::equals)) {
                notifyClose(delivery.session());
            }
            return;
        }
        if (!delivery.open() && ((!alreadyOpen && !hud) || !subscription.isSomeAnd(delivery.session()::equals))) {
            return;
        }
        if (delivery.kind() == WandUiDelivery.Kind.OPEN && !alreadyOpen && client.gui.screen() != null) {
            notifyClose(delivery.session());
            return;
        }
        context(client).filter(delivery.state().context()::equals).inspect(dimension -> {
            if (delivery.open()) {
                pendingAdvanced = none();
                advancedWaitingTicks = 0;
                if (!subscription.isSomeAnd(delivery.session()::equals)) {
                    session.clear();
                    selectedHudLayer = none();
                    feedback.clear();
                    recovery.reset();
                }
                hud = delivery.kind() == WandUiDelivery.Kind.HUD_OPEN;
                pendingHud = none();
                hudOpenRetry.reset();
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
            if (!hud && !alreadyOpen && session.state().isSome()) {
                client.gui.setScreen(new WandScreen(this));
            }
        });
    }

    public void tick(Minecraft client) {
        announceReadiness(client);
        validateContext(client);
        session.advanceTick();
        if (pendingAdvanced.isSome() && (client.gui.screen() != null || client.gui.overlay() != null
                || ++advancedWaitingTicks >= RESPONSE_TIMEOUT_TICKS)) {
            // The server might have switched scope despite a lost response. Re-establish HUD,
            // not the advanced request, after returning to gameplay.
            clear();
        }
        boolean gameplay = client.gui.screen() == null && client.gui.overlay() == null;
        if (reacquisition.shouldReopen(hud && gameplay && pendingAdvanced.isNone(), session.state().isNone())) {
            // The server may have revoked the old subscription while the hotbar changed.
            releaseContext(client);
        }
        if (pendingAdvanced.isNone() && (hud || (screen.isOpen() && client.gui.screen() instanceof WandScreen))) {
            subscription.inspect(id -> recovery.tick(session.awaitingState(), session.state().isNone(),
                    () -> requestRecovery(id)));
        }
        var heldContext = context(client);
        if (reacquisition.readyToOpen(subscription.isNone() && gameplay && heldContext.isSome())) {
            heldContext.inspect(dimension -> {
                subscriptionDimension = some(dimension);
                hudOpenRetry.tick(false, true, () -> requestHudOpening(client));
            });
        }
        if (client.gui.screen() instanceof WandScreen && !screen.isOpen()) {
            client.gui.setScreen(null);
        }
    }

    private void requestHudOpening(Minecraft client) {
        boolean retry = pendingHud.isSome();
        var nonce = UUID.randomUUID();
        pendingHud = some(nonce);
        try {
            // An unanswered compatible request may have raced vanilla's selected-slot update.
            // Reassert only the actual selected hotbar slot, never a client-claimed item.
            if (retry && client.player != null && client.getConnection() != null) {
                client.getConnection().send(new ServerboundSetCarriedItemPacket(
                        client.player.getInventory().getSelectedSlot()));
            }
            if (!sender.test(new UiRequest<>(nonce, WandUiAction.Simple.HUD_OPEN))) {
                pendingHud = none();
            }
        } catch (RuntimeException failure) {
            pendingHud = none();
            reportTransportFailure("Cannot open wand HUD subscription", failure);
        }
    }

    private void requestRecovery(UUID id) {
        session.expireSnapshot();
        screen.suspendInput();
        try {
            sender.test(new UiRequest<>(id, WandUiAction.Simple.RECOVER));
        } catch (RuntimeException failure) {
            reportTransportFailure("Cannot recover wand UI state", failure);
        }
    }

    /** Retry only the idempotent capability announcement, never a gameplay action. */
    private void announceReadiness(Minecraft client) {
        var connection = client.getConnection();
        if (readinessConnection != connection) {
            clear();
            readiness.reset();
            deliveryWatermark.reset();
            readinessConnection = connection;
        }
        if (connection == null || client.player == null) {
            return;
        }
        try {
            readiness.tick(() -> sender.test(new UiRequest<>(
                    WandUiAction.HELLO_TICKET, WandUiAction.Simple.HELLO)));
        } catch (RuntimeException failure) {
            reportTransportFailure("Cannot announce wand UI readiness", failure);
        }
    }

    private void validateContext(Minecraft client) {
        if (!ClientPacketScope.matches(readinessConnection, client.getConnection())) {
            clear();
            return;
        }
        context(client).match(dimension -> {
            if (subscriptionDimension.isSomeAnd(previous -> !previous.equals(dimension))) {
                releaseContext(client);
            } else {
                session.validateContext(dimension, true);
            }
            return true;
        }, () -> {
            releaseContext(client);
            return false;
        });
    }

    /** Revoke abandoned scope IDs once; connection changes must not send into a new server. */
    private void releaseContext(Minecraft client) {
        var closing = subscription;
        var opening = pendingHud;
        var advanced = pendingAdvanced;
        clear();
        if (ClientPacketScope.matches(readinessConnection, client.getConnection())) {
            closing.inspect(this::notifyClose);
            opening.filter(id -> !closing.isSomeAnd(id::equals)).inspect(this::notifyClose);
            advanced.filter(id -> !closing.isSomeAnd(id::equals) && !opening.isSomeAnd(id::equals))
                    .inspect(this::notifyClose);
        }
    }

    /** Network teardown is distinct from closing one UI subscription. */
    public void disconnect() {
        clear();
        readinessConnection = null;
        readiness.reset();
        deliveryWatermark.reset();
    }

    public void clear() {
        screen.close();
        surveyStatus = none();
        surveyControls.clearIntent();
        session.clear();
        feedback.clear();
        subscription = none();
        pendingHud = none();
        pendingAdvanced = none();
        advancedWaitingTicks = 0;
        hud = false;
        selectedHudLayer = none();
        hudOpenRetry.reset();
        reacquisition.reset();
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
