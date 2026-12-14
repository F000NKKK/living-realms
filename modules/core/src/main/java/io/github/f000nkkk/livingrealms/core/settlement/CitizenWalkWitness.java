package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Small, immutable remainder of an off-thread route; not an authority to move. */
public record CitizenWalkWitness(List<BlockPoint> cells, int cursor) {
    public CitizenWalkWitness {
        cells = List.copyOf(cells);
        if (cells.size() < 2 || cells.size() > CitizenRouteTask.MAX_STEPS + 1
                || cursor < 0 || cursor >= cells.size() - 1) {
            throw new IllegalArgumentException("Invalid route witness");
        }
    }

    public BlockPoint current() { return cells.get(cursor); }
    public BlockPoint next() { return cells.get(cursor + 1); }
    public int remaining() { return cells.size() - cursor - 1; }

    /** A flat witness at the horizontal lower bound cannot hide a shorter scaffold route. */
    public boolean atFlatLowerBound() {
        var source = current();
        var goal = cells.getLast();
        long distance = Math.abs((long) source.x() - goal.x()) + Math.abs((long) source.z() - goal.z());
        return source.y() == goal.y() && remaining() == distance;
    }

    public boolean applies(CitizenRouteTask route) {
        return current().equals(route.expected()) && cells.getLast().equals(route.goal())
                && remaining() <= route.remaining();
    }

    /** Preserve a suffix only after the exact proposed edge was committed. */
    public Option<CitizenWalkWitness> afterCommitted(BlockPoint source, BlockPoint destination) {
        if (!current().equals(source) || !next().equals(destination) || remaining() == 1) return none();
        return some(new CitizenWalkWitness(cells, cursor + 1));
    }
}
