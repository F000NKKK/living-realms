package io.github.f000nkkk.livingrealms.core.settlement;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Stable horizontal storage locality, independent of process-local partition handles. */
public record CitizenRegion(NamespacedId dimension, int blocksPerRegion, int x, int z) {
    public CitizenRegion {
        requireNonNull(dimension);
        if (blocksPerRegion <= 0) throw new IllegalArgumentException("Invalid region width");
    }

    public enum Rejection { UNKNOWN_SETTLEMENT, UNPLACED, OUTSIDE_TERRITORY }

    public static CitizenRegion at(NamespacedId dimension, BlockPoint point, int blocksPerRegion) {
        requireNonNull(point);
        if (blocksPerRegion <= 0) throw new IllegalArgumentException("Invalid region width");
        return new CitizenRegion(dimension, blocksPerRegion,
                Math.floorDiv(point.x(), blocksPerRegion), Math.floorDiv(point.z(), blocksPerRegion));
    }

    /** Resolve only verified positions. Unplaced residents remain in nonspatial storage. */
    public static Result<CitizenRegion, Rejection> resolve(SettlementRegistry settlements,
            CitizenPosition.State state, int blocksPerRegion) {
        requireNonNull(settlements);
        requireNonNull(state);
        if (blocksPerRegion <= 0) throw new IllegalArgumentException("Invalid region width");
        var settlement = settlements.find(state.identity().settlement());
        if (settlement.isNone()) return err(Rejection.UNKNOWN_SETTLEMENT);
        if (state.position().isNone()) return err(Rejection.UNPLACED);
        var home = settlement.toOptional().orElseThrow();
        var point = state.position().toOptional().orElseThrow();
        if (!home.territory().contains(point)) return err(Rejection.OUTSIDE_TERRITORY);
        return ok(at(home.dimension(), point, blocksPerRegion));
    }
}
