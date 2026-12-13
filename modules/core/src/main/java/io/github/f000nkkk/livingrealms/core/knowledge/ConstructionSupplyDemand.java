package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** One order/item's bounded backlog, independent of mining permissions and world mutation. */
public final class ConstructionSupplyDemand {
    private static final int BUFFER_DIVISOR = 10;
    private static final int MAX_REMAINING = PlacementMaterialAvailability.MAX_TOTAL_DEMAND;
    private static final int MAX_DISPATCH = MAX_REMAINING + ceilBuffer(MAX_REMAINING);

    public enum Failure { STALE_SCOPE, INVALID_COUNT, UNKNOWN_STOCK }

    /** Retain the same identity across ticks; a new approval or depot starts a new demand. */
    public record Scope(UUID order, UUID settlement, Revision approval, NamespacedId dimension,
            BlockPoint depot, NamespacedId item) {
        public Scope {
            requireNonNull(order);
            requireNonNull(settlement);
            requireNonNull(approval);
            requireNonNull(dimension);
            requireNonNull(depot);
            requireNonNull(item);
        }
    }

    private final Scope scope;
    private final int missing;
    private final int buffer;
    private final int dispatch;

    private ConstructionSupplyDemand(Scope scope, int missing, int buffer, int dispatch) {
        this.scope = scope;
        this.missing = missing;
        this.buffer = buffer;
        this.dispatch = dispatch;
    }

    public Scope scope() {
        return scope;
    }

    /** Actual placement shortage, not including the reserve or any in-flight delivery. */
    public int missing() {
        return missing;
    }

    /** Retained until placement completes; a partial delivery does not repeatedly add a reserve. */
    public int buffer() {
        return buffer;
    }

    /** New units worth assigning after confirmed stock and already-assigned units are counted. */
    public int dispatch() {
        return dispatch;
    }

    /**
     * Reconcile against a fresh authorized depot observation and existing assignments.
     * Outstanding counts only unfulfilled jobs for this exact scope; already deposited
     * stock belongs only in available. The host must register assignment before running
     * this again. A refusal never changes the previous view or grants permission to mine.
     */
    public static Result<ConstructionSupplyDemand, Failure> reconcile(Scope scope, int remaining,
            Option<Integer> available, int outstanding, Option<ConstructionSupplyDemand> previous) {
        requireNonNull(scope);
        requireNonNull(available);
        requireNonNull(previous);
        if (previous.isSomeAnd(plan -> !plan.scope.equals(scope))) return err(Failure.STALE_SCOPE);
        if (remaining < 0 || remaining > MAX_REMAINING || outstanding < 0 || outstanding > MAX_DISPATCH) {
            return err(Failure.INVALID_COUNT);
        }
        if (remaining == 0) return ok(new ConstructionSupplyDemand(scope, 0, 0, 0));
        if (available.isNone()) return err(Failure.UNKNOWN_STOCK);
        int stock = available.toOptional().orElseThrow();
        if (stock < 0) return err(Failure.INVALID_COUNT);
        int missing = Math.max(0, remaining - stock);
        int priorBuffer = previous.map(ConstructionSupplyDemand::buffer).toOptional().orElse(0);
        int buffer = Math.max(priorBuffer, ceilBuffer(missing));
        int unassigned = (int) Math.max(0, (long) remaining + buffer - stock - outstanding);
        return ok(new ConstructionSupplyDemand(scope, missing, buffer, unassigned));
    }

    private static int ceilBuffer(int shortage) {
        return Math.ceilDiv(shortage, BUFFER_DIVISOR);
    }
}
