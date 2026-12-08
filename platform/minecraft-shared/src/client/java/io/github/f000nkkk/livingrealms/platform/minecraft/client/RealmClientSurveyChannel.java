package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import java.util.function.Consumer;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.platform.spatial.SurveyPageDelivery;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyPageRequest;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;

import static java.util.Objects.requireNonNull;

/**
 * Shared client transport boundary, main thread only. At most one outstanding
 * read, no unsolicited packet storage. The caller must independently validate
 * live wand scope, target and survey geometry before admitting a response.
 */
public final class RealmClientSurveyChannel {

    private record Pending(Connection connection, Object world, SurveyPageRequest request,
            Consumer<SurveyPageDelivery> receiver) {}

    private final Predicate<SurveyPageRequest> sender;
    private Pending pending;

    public RealmClientSurveyChannel(Predicate<SurveyPageRequest> sender) {
        this.sender = requireNonNull(sender);
    }

    /** Caller owns scheduling and timeout; no automatic retries at this boundary. */
    public boolean request(SurveyPageRequest request, Consumer<SurveyPageDelivery> receiver) {
        requireNonNull(request);
        requireNonNull(receiver);
        var client = Minecraft.getInstance();
        var listener = client.getConnection();
        if (pending != null || !request.valid() || listener == null || client.level == null) {
            return false;
        }
        var attempt = new Pending(listener.getConnection(), client.level, request, receiver);
        pending = attempt;
        boolean sent = false;
        try {
            sent = sender.test(request);
            return sent;
        } finally {
            if (!sent && pending == attempt) {
                pending = null;
            }
        }
    }

    public void accept(SurveyPageDelivery delivery, Connection origin) {
        requireNonNull(delivery);
        var current = pending;
        if (current == null || current.connection() != origin || !MinecraftClientPacketScope.accepts(origin)
                || Minecraft.getInstance().level != current.world()) {
            return;
        }
        var request = current.request();
        if (!request.session().equals(delivery.scope().session()) || request.start() != delivery.page().start()
                || request.surveyId().isSomeAnd(id -> !id.equals(delivery.page().surveyId()))) {
            return;
        }
        pending = null;
        current.receiver().accept(delivery);
    }

    /** Invalidate pending callbacks on disconnect, context loss or caller timeout. */
    public void clear() {
        pending = null;
    }
}
