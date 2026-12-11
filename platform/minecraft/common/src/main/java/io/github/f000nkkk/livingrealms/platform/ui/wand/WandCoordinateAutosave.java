package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Some;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** One transient coordinate form: single submission, bounded debounce, no retry of failure. */
public final class WandCoordinateAutosave {
    private static final int STABLE_TICKS = 7;

    public enum Status { CLEAN, EDITING, WAITING, APPLIED, FAILED }

    private WandUiState source;
    private WandUiAction.Coordinates candidate;
    private WandUiAction.Coordinates attempted;
    private WandUiAction.Coordinates pending;
    private Status status = Status.CLEAN;
    private int ticks;

    public WandCoordinateAutosave(WandUiState source) {
        this.source = requireNonNull(source);
        if (!source.coordinatesAvailable()) throw new IllegalArgumentException("Coordinate form unavailable");
    }

    /** Retain the form only for renewal of the same context or exact authoritative readback. */
    public boolean accept(WandUiState current) {
        requireNonNull(current);
        if (source.sameCoordinateContext(current)) {
            if (pending != null && !source.ticket().equals(current.ticket())) failed();
            source = current;
            return true;
        }
        if (pending == null || source.ticket().equals(current.ticket())
                || !matchingReply(source, current, pending)) return false;
        source = current;
        pending = null;
        attempted = null;
        candidate = null;
        ticks = 0;
        status = Status.APPLIED;
        return true;
    }

    private static boolean matchingReply(WandUiState source, WandUiState reply, WandUiAction.Coordinates sent) {
        if (!reply.coordinatesAvailable() || !source.dimension().equals(reply.dimension())
                || source.mode() != reply.mode() || !source.selectedType().equals(reply.selectedType())
                || !source.target().equals(reply.target()) || !matches(reply, sent)) return false;
        if (source.mode() == RealmWandMode.CREATE) {
            return source.draft().equals(reply.draft());
        }
        return source.draft().isSomeAnd(before -> reply.draft().isSomeAnd(after -> before.type().equals(after.type())))
                && source.selectionPreview().equals(reply.selectionPreview())
                && source.selectionComplete() == reply.selectionComplete();
    }

    private static boolean matches(WandUiState state, WandUiAction.Coordinates pair) {
        return state.firstCoordinate().isSomeAnd(pair.first()::equals)
                && state.secondCoordinate().isSomeAnd(pair.second()::equals);
    }

    /**
     * Call once per client tick; an absent proposal interrupts the debounce
     * (invalid, dragging, unpainted or inactive). An unchanged attempted pair
     * never submits again, even after an unrelated renewed ticket.
     */
    public Option<WandUiAction.Coordinates> poll(Option<WandUiAction.Coordinates> proposed, boolean immediate) {
        requireNonNull(proposed);
        if (pending != null) return none();
        if (!(proposed instanceof Some<WandUiAction.Coordinates>(var pair))) {
            candidate = null;
            ticks = 0;
            return none();
        }
        boolean unchanged = matches(source, pair);
        if (unchanged || pair.equals(attempted)) {
            candidate = null;
            ticks = 0;
            if (unchanged && status == Status.EDITING) status = Status.CLEAN;
            return none();
        }
        if (!pair.equals(candidate)) {
            candidate = pair;
            ticks = 0;
            status = Status.EDITING;
        }
        if (!immediate && ++ticks < STABLE_TICKS) return none();
        attempted = pair;
        pending = pair;
        status = Status.WAITING;
        return some(pair);
    }

    /** The transport rejected, or the feature timed out. No replay. */
    public void failed() {
        pending = null;
        status = Status.FAILED;
    }

    public NamespacedId dimension() {
        return source.dimension();
    }

    public Status status() {
        return status;
    }
}
