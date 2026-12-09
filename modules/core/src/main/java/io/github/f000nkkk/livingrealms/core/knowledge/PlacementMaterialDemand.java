package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Bounded historical item demand. Only a trusted placement capability may
 * resolve a state to its cost. No inventory inspection, mutation or approval.
 * Initial contract supports one ordinary item identity per desired state.
 */
public final class PlacementMaterialDemand {

    public static final int MAX_ITEMS_PER_CELL = 64;

    public sealed interface Failure permits Admission, Unsupported, MemoryRejected {}

    public enum Admission implements Failure { LIMIT, COUNT, METADATA }

    public record Unsupported(SampleBlockState state) implements Failure {
        public Unsupported {
            requireNonNull(state);
        }
    }

    public record MemoryRejected(MemoryError cause) implements Failure {
        public MemoryRejected {
            requireNonNull(cause);
        }
    }

    /** Trusted adapter cost. Component-bearing or multi-ingredient items are not represented. */
    public record Cost(NamespacedId item, int itemsPerCell) {
        public Cost {
            requireNonNull(item);
            if (itemsPerCell <= 0 || itemsPerCell > MAX_ITEMS_PER_CELL
                    || item.namespace().length() > SampleBlockState.MAX_IDENTIFIER_LENGTH
                    || item.path().length() > SampleBlockState.MAX_IDENTIFIER_LENGTH) {
                throw new IllegalArgumentException("Invalid trusted placement cost");
            }
        }
    }

    public record ItemCount(NamespacedId item, int count) {}

    @FunctionalInterface
    public interface Resolver {
        Option<Cost> resolve(SampleBlockState state);
    }

    private PlacementMaterialDemand() {}

    /**
     * All-or-nothing, deterministic item ID order. Validate the entire input
     * before invoking the resolver. A denied scratch allocation or unsupported
     * state never returns a misleading partial result. Call on the resolver owner.
     * Bounded reference metadata is GC-managed; counters use LRMS scratch.
     */
    public static Result<List<ItemCount>, Failure> resolve(
            List<RepeatingSampleProfile.StateCount> states, Resolver resolver, MemoryBudget budget) {
        requireNonNull(states);
        requireNonNull(resolver);
        requireNonNull(budget);
        if (states.size() > SampleArchiveCodec.MAX_PALETTE) {
            return err(Admission.LIMIT);
        }
        // Detach the bounded input before invoking foreign callbacks.
        var input = List.copyOf(states);
        int cells = 0;
        for (var entry : input) {
            if (entry.count() <= 0 || entry.count() > SampleArchiveCodec.MAX_BLOCKS - cells) {
                return err(Admission.COUNT);
            }
            if (!requireNonNull(entry.state()).fitsMetadata()) {
                return err(Admission.METADATA);
            }
            cells += entry.count();
        }
        if (input.isEmpty()) {
            return ok(List.of());
        }
        try (var scratch = new MemoryScope(budget, MemoryBackend.HEAP)) {
            return scratch.allocateIntArray(input.size()).<Failure>mapErr(MemoryRejected::new)
                    .andThen(counts -> {
                        var slots = new TreeMap<NamespacedId, Integer>();
                        for (var entry : input) {
                            var resolved = requireNonNull(resolver.resolve(entry.state()));
                            if (resolved.isNone()) {
                                return err(new Unsupported(entry.state()));
                            }
                            var cost = resolved.toOptional().orElseThrow();
                            int slot = slots.computeIfAbsent(cost.item(), ignored -> slots.size());
                            // Total cells <= 4096 and cost <= 64, so int arithmetic is exact.
                            counts.set(slot, counts.get(slot) + entry.count() * cost.itemsPerCell());
                        }
                        var result = new ArrayList<ItemCount>(slots.size());
                        slots.forEach((item, slot) -> result.add(new ItemCount(item, counts.get(slot))));
                        return ok(List.copyOf(result));
                    });
        }
    }
}
