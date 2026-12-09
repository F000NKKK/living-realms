package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.HashSet;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Small, detached, complete group of distinct physical container snapshots. */
public final class StorageStockGroup implements PlacementMaterialAvailability.Reader {

    public static final int MAX_SOURCES = 64;

    public record Source(NamespacedId dimension, BlockPoint position, StorageStockSnapshot snapshot) {
        public Source {
            requireNonNull(dimension);
            requireNonNull(position);
            requireNonNull(snapshot);
        }
    }

    public enum Failure { LIMIT, DIMENSION, DUPLICATE }

    private final List<Source> sources;

    private StorageStockGroup(List<Source> sources) {
        this.sources = sources;
    }

    /**
     * Caller supplies a complete authorized same-boundary read. A double chest
     * is represented by two separate physical halves, never a combined view.
     * Bounded reference metadata only; no retained numeric aggregation array.
     */
    public static Result<StorageStockGroup, Failure> capture(NamespacedId dimension, List<Source> sources) {
        requireNonNull(dimension);
        requireNonNull(sources);
        if (sources.size() > MAX_SOURCES) {
            return err(Failure.LIMIT);
        }
        var input = List.copyOf(sources);
        var positions = new HashSet<BlockPoint>();
        for (var source : input) {
            if (!dimension.equals(source.dimension())) {
                return err(Failure.DIMENSION);
            }
            if (!positions.add(source.position())) {
                return err(Failure.DUPLICATE);
            }
        }
        return ok(new StorageStockGroup(input));
    }

    /** Overflow is unknown, never a wrapped or silently truncated quantity. */
    @Override
    public Option<Integer> available(NamespacedId item) {
        requireNonNull(item);
        int total = 0;
        for (var source : sources) {
            int amount = source.snapshot().available(item).toOptional().orElseThrow();
            if (amount > Integer.MAX_VALUE - total) {
                return none();
            }
            total += amount;
        }
        return some(total);
    }
}
