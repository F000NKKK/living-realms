package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.RealmWandItem;
import io.github.f000nkkk.livingrealms.platform.ui.ClientUiSession;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiAction;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiState;
import net.minecraft.client.Minecraft;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Physical-client wand state adapter; no game classes enter the common UI contracts. */
public final class WandClientUi {

    private final ClientUiSession<WandUiAction, NamespacedId, WandUiState> session = new ClientUiSession<>();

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
