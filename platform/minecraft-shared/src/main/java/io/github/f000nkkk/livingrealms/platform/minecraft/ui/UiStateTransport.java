package io.github.f000nkkk.livingrealms.platform.minecraft.ui;

import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.logging.LogEvent;
import io.github.f000nkkk.livingrealms.foundation.logging.LogLevel;
import io.github.f000nkkk.livingrealms.foundation.logging.Logger;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.logging.Slf4jLoggerFactory;
import io.github.f000nkkk.livingrealms.platform.ui.UiError;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import net.minecraft.server.level.ServerPlayer;

import static java.util.Objects.requireNonNull;

/** Optional private state delivery on the server owner thread; snapshot creation is lazy. */
public final class UiStateTransport<S> {

    private static final NamespacedId CATEGORY = new NamespacedId(LivingRealmsCore.MOD_ID, "ui/state_transport");
    private static final Logger LOGGER = new Slf4jLoggerFactory().get(CATEGORY);
    private static final String ERROR_FIELD = "error";
    private static final String ERROR_MESSAGE = "Cannot submit UI state to transport";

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
        try {
            if (!supports.test(player)) {
                return false;
            }
        } catch (RuntimeException failure) {
            report(failure);
            return false;
        }
        // Domain snapshot failures are not swallowed as transport failures.
        return snapshot.get().match(state -> {
            try {
                sender.accept(player, state);
                return true;
            } catch (RuntimeException failure) {
                report(failure);
                return false;
            }
        }, () -> false);
    }

    private static void report(RuntimeException failure) {
        LOGGER.log(LogLevel.DEBUG, () -> new LogEvent(CATEGORY, ERROR_MESSAGE,
                Map.of(ERROR_FIELD, UiError.REQUEST_TRANSPORT.descriptor().code().value()), none(), some(failure)));
    }
}
