package io.github.f000nkkk.livingrealms.platform.ui;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiPredicate;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** One undelivered action outcome per live player scope. Owner-thread only. */
public final class UiPendingFeedback<S> {

    private static final class Entry<S> {
        private S scope;
        private UiActionFeedback feedback;
    }

    private final Thread owner = Thread.currentThread();
    private final int capacity;
    private final Map<UUID, Entry<S>> entries = new HashMap<>();
    private final UiEntryPool<Entry<S>> pool = new UiEntryPool<>(Entry::new);

    public UiPendingFeedback(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Invalid UI feedback capacity");
        }
        this.capacity = capacity;
    }

    /** Preserve first outcome in a scope; a newer scope may replace an obsolete outcome. */
    public Result<Unit, UiError> record(UUID player, S scope, UUID ticket, UiActionFeedback.Outcome outcome) {
        checkOwner();
        requireNonNull(player);
        requireNonNull(scope);
        requireNonNull(ticket);
        requireNonNull(outcome);
        var entry = entries.get(player);
        if (entry == null) {
            if (entries.size() >= capacity) {
                return err(UiError.REQUEST_UNAVAILABLE);
            }
            entry = pool.acquire();
            entries.put(player, entry);
        } else if (entry.scope.equals(scope)) {
            return ok();
        }
        entry.scope = scope;
        entry.feedback = new UiActionFeedback(ticket, outcome);
        return ok();
    }

    /** Read without consuming. The transport may refuse or fail after capturing the snapshot. */
    public Option<UiActionFeedback> peek(UUID player, S scope) {
        checkOwner();
        requireNonNull(scope);
        var entry = entries.get(requireNonNull(player));
        return entry != null && entry.scope.equals(scope) ? some(entry.feedback) : none();
    }

    /** Retire only the exact immutable feedback instance submitted to the transport. */
    public boolean acknowledge(UUID player, S scope, UiActionFeedback feedback) {
        checkOwner();
        requireNonNull(scope);
        requireNonNull(feedback);
        var entry = entries.get(requireNonNull(player));
        if (entry == null || !entry.scope.equals(scope) || entry.feedback != feedback) {
            return false;
        }
        entries.remove(player);
        recycle(entry);
        return true;
    }

    /** A stale publication must not remove feedback belonging to a newer scope. */
    public Option<UiActionFeedback> take(UUID player, S scope) {
        var feedback = peek(player, scope);
        feedback.inspect(value -> acknowledge(player, scope, value));
        return feedback;
    }

    public void cancel(UUID player) {
        checkOwner();
        var entry = entries.remove(requireNonNull(player));
        if (entry != null) {
            recycle(entry);
        }
    }

    public void retain(BiPredicate<UUID, S> live) {
        checkOwner();
        requireNonNull(live);
        var iterator = entries.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var value = entry.getValue();
            if (!live.test(entry.getKey(), value.scope)) {
                iterator.remove();
                recycle(value);
            }
        }
    }

    private void recycle(Entry<S> entry) {
        entry.scope = null;
        entry.feedback = null;
        pool.release(entry);
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("UI feedback belongs to another thread");
        }
    }
}
