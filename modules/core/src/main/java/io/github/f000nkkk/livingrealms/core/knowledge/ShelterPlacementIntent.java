package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;

/** Detached single-slot, full-block intent; never a capability or replay permission. */
public record ShelterPlacementIntent(UUID order, UUID settlement, UUID worker, Revision approval,
        int cellIndex, NamespacedId dimension, BlockPoint target, NamespacedId beforeBlock,
        NamespacedId desiredBlock, BlockPoint source, int slot, NamespacedId item,
        int beforeCount, int cost) {

    public enum Recovery { UNCHANGED, APPLIED, ITEM_ONLY, BLOCK_ONLY, CONFLICT, UNAVAILABLE }

    /** Zero count denotes an actually empty slot, normalized by the trusted reader. */
    public record Observation(NamespacedId block, NamespacedId item, int count) {
        public Observation {
            requireNonNull(block);
            requireNonNull(item);
            if (count < 0) throw new IllegalArgumentException("Negative observed stack");
        }
    }

    public ShelterPlacementIntent {
        requireNonNull(order);
        requireNonNull(settlement);
        requireNonNull(worker);
        requireNonNull(approval);
        requireNonNull(target);
        requireNonNull(source);
        checkId(dimension);
        checkId(beforeBlock);
        checkId(desiredBlock);
        checkId(item);
        if (cellIndex < 0 || cellIndex >= SampleArchiveCodec.MAX_BLOCKS
                || slot < 0 || slot >= StorageStockSnapshot.MAX_SLOTS
                || cost <= 0 || cost > PlacementMaterialDemand.MAX_ITEMS_PER_CELL
                || beforeCount < cost || target.equals(source) || beforeBlock.equals(desiredBlock)) {
            throw new IllegalArgumentException("Invalid placement intent");
        }
    }

    private static void checkId(NamespacedId id) {
        requireNonNull(id);
        if (id.namespace().length() > SampleBlockState.MAX_IDENTIFIER_LENGTH
                || id.path().length() > SampleBlockState.MAX_IDENTIFIER_LENGTH) {
            throw new IllegalArgumentException("Placement intent identifier too long");
        }
    }

    public int afterCount() {
        return beforeCount - cost;
    }

    /** Match the logical reservation and its exact cost, not native authority or stock. */
    public boolean matches(ShelterWorkReservations.PendingStep pending, NamespacedId currentDimension) {
        requireNonNull(pending);
        requireNonNull(currentDimension);
        var step = pending.step();
        return order.equals(step.order()) && settlement.equals(step.settlement()) && worker.equals(step.worker())
                && approval.equals(step.approval()) && cellIndex == step.index() && dimension.equals(currentDimension)
                && target.equals(step.cell().point()) && step.cell().block().isSomeAnd(desiredBlock::equals)
                && pending.cost().isSomeAnd(value -> item.equals(value.item()) && cost == value.itemsPerCell());
    }

    /** Observation equality does not prove authorship or grant replay. */
    public Recovery classify(Option<Observation> observation) {
        requireNonNull(observation);
        if (observation.isNone()) return Recovery.UNAVAILABLE;
        var current = observation.toOptional().orElseThrow();
        if (!item.equals(current.item())) return Recovery.CONFLICT;
        if (current.block().equals(beforeBlock)) {
            if (current.count() == beforeCount) return Recovery.UNCHANGED;
            if (current.count() == afterCount()) return Recovery.ITEM_ONLY;
        } else if (current.block().equals(desiredBlock)) {
            if (current.count() == afterCount()) return Recovery.APPLIED;
            if (current.count() == beforeCount) return Recovery.BLOCK_ONLY;
        }
        return Recovery.CONFLICT;
    }
}
