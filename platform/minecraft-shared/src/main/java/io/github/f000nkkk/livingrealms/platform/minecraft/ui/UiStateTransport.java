package io.github.f000nkkk.livingrealms.platform.minecraft.ui;

import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import net.minecraft.server.level.ServerPlayer;

import static java.util.Objects.requireNonNull;

/** Optional private state delivery on the server owner thread; snapshot creation is lazy. */
public final class UiStateTransport<S> {

    private final Predicate<ServerPlayer> supports;
    private final BiConsumer<ServerPlayer, S> sender;

    public UiStateTransport(Predicate<ServerPlayer> supports, BiConsumer<ServerPlayer, S> sender) {
        this.supports = requireNonNull(supports);
        this.sender = requireNonNull(sender);
    }

    public static <S> UiStateTransport<S> disabled() {
        return new UiStateTransport<>(player -> false, (player, state) -> {});
    }

    /** Do not issue a ticket for a connection without the feature channel. */
    public boolean publish(ServerPlayer player, Supplier<Option<S>> snapshot) {
        requireNonNull(player);
        requireNonNull(snapshot);
        if (!supports.test(player)) {
            return false;
        }
        return snapshot.get().match(state -> {
            sender.accept(player, state);
            return true;
        }, () -> false);
    }
}
