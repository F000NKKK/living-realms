package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import java.util.function.Consumer;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.platform.spatial.SurveyExchange;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyPageDelivery;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyPageRequest;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyReadRetry;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;

import static java.util.Objects.requireNonNull;

/** Main-thread transport with one pending logical read and finite correlated retries. */
public final class RealmClientSurveyChannel {

    private record Pending(Connection connection, Object world, Consumer<SurveyPageDelivery> receiver) {}

    private final Predicate<SurveyExchange.Request> sender;
    private final SurveyReadRetry retry = new SurveyReadRetry();
    private Pending pending;

    public RealmClientSurveyChannel(Predicate<SurveyExchange.Request> sender) {
        this.sender = requireNonNull(sender);
    }

    /** Queues one logical read; true means admitted locally, not transmitted or authorized. */
    public boolean request(SurveyPageRequest request, Consumer<SurveyPageDelivery> receiver) {
        requireNonNull(request);
        requireNonNull(receiver);
        var client = Minecraft.getInstance();
        var listener = client.getConnection();
        if (pending != null || listener == null || client.level == null || !retry.start(request)) {
            return false;
        }
        pending = new Pending(listener.getConnection(), client.level, receiver);
        return true;
    }

    public void tick(Minecraft client) {
        var current = pending;
        if (current == null) {
            return;
        }
        if (!MinecraftClientPacketScope.accepts(current.connection()) || client.level != current.world()) {
            clear();
            return;
        }
        // Unsupported or temporarily refused sends consume an attempt as well.
        retry.tick().inspect(sender::test);
        if (!retry.pending()) {
            pending = null;
        }
    }

    public boolean pending() {
        return retry.pending();
    }

    public void accept(SurveyExchange.Reply reply, Connection origin) {
        requireNonNull(reply);
        var current = pending;
        if (current == null || current.connection() != origin || !MinecraftClientPacketScope.accepts(origin)
                || Minecraft.getInstance().level != current.world() || !retry.accept(reply)) {
            return;
        }
        pending = null;
        current.receiver().accept(reply.delivery());
    }

    public void clear() {
        retry.clear();
        pending = null;
    }
}
