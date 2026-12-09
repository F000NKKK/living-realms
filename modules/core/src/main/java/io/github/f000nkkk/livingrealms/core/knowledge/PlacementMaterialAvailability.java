package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Read-only comparison of historical demand against a trusted inventory snapshot. */
public final class PlacementMaterialAvailability {

    public static final int MAX_TOTAL_DEMAND = SampleArchiveCodec.MAX_BLOCKS
            * PlacementMaterialDemand.MAX_ITEMS_PER_CELL;

    public sealed interface Failure permits Admission, Unavailable, InvalidStock {}

    public enum Admission implements Failure { LIMIT, COUNT, METADATA, ORDER }

    public record Unavailable(NamespacedId item) implements Failure {}

    public record InvalidStock(NamespacedId item) implements Failure {}

    public record Line(NamespacedId item, int required, int available, int missing) {}

    /** Read one exact ordinary-item quantity from a stable, authorized snapshot. */
    @FunctionalInterface
    public interface Reader {
        Option<Integer> available(NamespacedId item);
    }

    private PlacementMaterialAvailability() {}

    /**
     * Accept only the canonical sorted unique output of PlacementMaterialDemand.
     * Validate before callbacks and refuse the entire report on unknown or invalid
     * stock, rather than reporting an invented zero. No reservations or writes.
     * Bounded immutable reference DTOs; scalar arithmetic needs no LRMS scratch.
     */
    public static Result<List<Line>, Failure> compare(
            List<PlacementMaterialDemand.ItemCount> demand, Reader reader) {
        requireNonNull(demand);
        requireNonNull(reader);
        if (demand.size() > SampleArchiveCodec.MAX_PALETTE) {
            return err(Admission.LIMIT);
        }
        var input = List.copyOf(demand);
        int total = 0;
        NamespacedId previous = null;
        for (var entry : input) {
            if (entry.count() <= 0 || entry.count() > MAX_TOTAL_DEMAND - total) {
                return err(Admission.COUNT);
            }
            var item = requireNonNull(entry.item());
            if (item.namespace().length() > SampleBlockState.MAX_IDENTIFIER_LENGTH
                    || item.path().length() > SampleBlockState.MAX_IDENTIFIER_LENGTH) {
                return err(Admission.METADATA);
            }
            if (previous != null && previous.compareTo(item) >= 0) {
                return err(Admission.ORDER);
            }
            previous = item;
            total += entry.count();
        }
        if (input.isEmpty()) {
            return ok(List.of());
        }
        var result = new ArrayList<Line>(input.size());
        for (var entry : input) {
            var stock = requireNonNull(reader.available(entry.item()));
            if (stock.isNone()) {
                return err(new Unavailable(entry.item()));
            }
            int available = stock.toOptional().orElseThrow();
            if (available < 0) {
                return err(new InvalidStock(entry.item()));
            }
            result.add(new Line(entry.item(), entry.count(), available, Math.max(0, entry.count() - available)));
        }
        return ok(List.copyOf(result));
    }
}
