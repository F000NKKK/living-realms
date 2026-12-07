package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import java.util.UUID;
import java.util.function.Predicate;
import io.github.f000nkkk.livingrealms.platform.ui.UiRequest;
import static java.util.Objects.requireNonNull;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.RealmWandItem;
import io.github.f000nkkk.livingrealms.platform.ui.ClientUiSession;
import io.github.f000nkkk.livingrealms.platform.ui.theme.RealmUiThemes;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiTheme;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiAction;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiLayout;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiState;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiDelivery;
import io.github.f000nkkk.livingrealms.platform.ui.widget.UiScreenSession;
import net.minecraft.client.Minecraft;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Physical-client wand state adapter; no game classes enter the common UI contracts. */
public final class WandClientUi {

    private static final int RESPONSE_TIMEOUT_TICKS = 100;

    private final ClientUiSession<WandUiAction, NamespacedId, WandUiState> session =
            new ClientUiSession<>(RESPONSE_TIMEOUT_TICKS);

    private final UiScreenSession<WandUiAction, NamespacedId, WandUiState> screen =
            new UiScreenSession<>();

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

    public void openScreen() {
        screen.open();
    }

    public void closeScreen() {
        clear();
    }

    /** Synchronize before rendering or handling input; never recreate a controller every frame. */
    public Option<UiScreenSession.View<WandUiAction>> screenProjection(int viewportWidth, int viewportHeight) {
        validateContext(Minecraft.getInstance());
        return screen.synchronize(state(), viewportWidth, viewportHeight, !awaitingState(),
                snapshot -> new WandUiLayout(snapshot, viewportWidth, viewportHeight, theme.metrics()).interaction());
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
            return session.submit(action, sender);
        } finally {
            if (session.awaitingState() || state().isNone()) {
                screen.suspendInput();
            }
        }
    }

    public void accept(WandUiDelivery delivery) {
        var client = Minecraft.getInstance();
        boolean alreadyOpen = client.gui.screen() instanceof WandScreen && screen.isOpen();
        if (!alreadyOpen && (!delivery.open() || client.gui.screen() != null)) {
            return;
        }
        context(client).filter(delivery.state().context()::equals).inspect(dimension -> {
            var previous = session.state();
            session.accept(delivery.state(), dimension, true);
            if (!previous.equals(session.state())) {
                screen.suspendInput();
            }
            if (!alreadyOpen && session.state().isSome()) {
                client.gui.setScreen(new WandScreen(this));
            }
        });
    }

    public void tick(Minecraft client) {
        validateContext(client);
        session.advanceTick();
        if (client.gui.screen() instanceof WandScreen && !screen.isOpen()) {
            client.gui.setScreen(null);
        }
    }

    private void validateContext(Minecraft client) {
        context(client).match(dimension -> {
            if (session.state().isSomeAnd(snapshot -> !snapshot.context().equals(dimension))) {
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
    }

    private static Option<NamespacedId> context(Minecraft client) {
        if (client.level == null || client.player == null || !RealmWandItem.holdingWand(client.player)) {
            return none();
        }
        return NamespacedId.parse(client.level.dimension().identifier().toString())
                .match(id -> some(id), error -> none());
    }
}
