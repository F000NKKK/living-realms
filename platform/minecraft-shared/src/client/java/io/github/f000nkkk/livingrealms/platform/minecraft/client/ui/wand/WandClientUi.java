package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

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
import net.minecraft.client.Minecraft;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Physical-client wand state adapter; no game classes enter the common UI contracts. */
public final class WandClientUi {

    private static final int RESPONSE_TIMEOUT_TICKS = 100;

    private final ClientUiSession<WandUiAction, NamespacedId, WandUiState> session =
            new ClientUiSession<>(RESPONSE_TIMEOUT_TICKS);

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

    /** Project current authoritative actions into a caller-provided scroll viewport. */
    public Option<WandUiLayout> layout(int viewportWidth, int viewportHeight) {
        return state().map(snapshot -> new WandUiLayout(snapshot, viewportWidth, viewportHeight, theme.metrics()));
    }

    public boolean awaitingState() {
        return session.awaitingState();
    }

    public boolean timedOut() {
        return session.timedOut();
    }

    /** Recheck the live world and held item before spending the displayed ticket. */
    public boolean submit(WandUiAction action) {
        validateContext(Minecraft.getInstance());
        return session.submit(action, sender);
    }

    public void accept(WandUiState state) {
        context(Minecraft.getInstance()).match(dimension -> {
            session.accept(state, dimension, true);
            return true;
        }, () -> {
            clear();
            return false;
        });
    }

    public void tick(Minecraft client) {
        validateContext(client);
        session.advanceTick();
    }

    private void validateContext(Minecraft client) {
        context(client).match(dimension -> {
            session.validateContext(dimension, true);
            return true;
        }, () -> {
            clear();
            return false;
        });
    }

    public void clear() {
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
