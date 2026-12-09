package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/**
 * Detached read-only stock of one authorized logical container.
 * No live slots, inventory access, reservations or extraction rights.
 */
public final class StorageStockSnapshot implements PlacementMaterialAvailability.Reader {

    public static final int MAX_SLOTS = 256;

    public enum Role {
        STORAGE, PRODUCTION_INPUT, FUEL, PRODUCTION_OUTPUT, TRANSIT;

        public boolean contributesStock() {
            return this == STORAGE || this == PRODUCTION_OUTPUT;
        }
    }

    /** Occupied ordinary-item slot; the adapter must exclude nonordinary stacks. */
    public record Slot(NamespacedId item, int count, Role role) {}

    public sealed interface Failure permits Admission, MemoryRejected {}

    public enum Admission implements Failure { LIMIT, COUNT, METADATA }

    public record MemoryRejected(MemoryError cause) implements Failure {}

    private final Map<NamespacedId, Integer> stock;

    private StorageStockSnapshot(Map<NamespacedId, Integer> stock) {
        this.stock = Map.copyOf(stock);
    }

    /**
     * Caller supplies all eligible occupied slots from one complete, stable,
     * authorized read on the inventory owner thread. Never pass a partial
     * or unavailable container as an empty list. Each slot appears once.
     * Numeric aggregation uses temporary LRMS storage; bounded detached
     * reference metadata is GC-managed and does not retain the budget.
     */
    public static Result<StorageStockSnapshot, Failure> capture(List<Slot> slots, MemoryBudget budget) {
        requireNonNull(slots);
        requireNonNull(budget);
        if (slots.size() > MAX_SLOTS) {
            return err(Admission.LIMIT);
        }
        var input = List.copyOf(slots);
        int total = 0;
        for (var slot : input) {
            if (slot.count() <= 0 || slot.count() > Integer.MAX_VALUE - total) {
                return err(Admission.COUNT);
            }
            var item = requireNonNull(slot.item());
            requireNonNull(slot.role());
            if (item.namespace().length() > SampleBlockState.MAX_IDENTIFIER_LENGTH
                    || item.path().length() > SampleBlockState.MAX_IDENTIFIER_LENGTH) {
                return err(Admission.METADATA);
            }
            total += slot.count();
        }
        if (input.isEmpty()) {
            return ok(new StorageStockSnapshot(Map.of()));
        }
        try (var scratch = new MemoryScope(budget, MemoryBackend.HEAP)) {
            return scratch.allocateIntArray(input.size()).<Failure>mapErr(MemoryRejected::new)
                    .map(counts -> {
                        var indices = new HashMap<NamespacedId, Integer>();
                        for (var slot : input) {
                            if (slot.role().contributesStock()) {
                                int index = indices.computeIfAbsent(slot.item(), ignored -> indices.size());
                                counts.set(index, counts.get(index) + slot.count());
                            }
                        }
                        var result = new HashMap<NamespacedId, Integer>();
                        indices.forEach((item, index) -> result.put(item, counts.get(index)));
                        return new StorageStockSnapshot(result);
                    });
        }
    }

    /** Known zero is valid only because this is a complete snapshot of one source. */
    @Override
    public Option<Integer> available(NamespacedId item) {
        return some(stock.getOrDefault(requireNonNull(item), 0));
    }
}
