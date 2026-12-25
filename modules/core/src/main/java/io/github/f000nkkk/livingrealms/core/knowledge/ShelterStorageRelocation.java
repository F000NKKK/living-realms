package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static java.util.Objects.requireNonNull;

/** Detached storage relocation proposal. Never transfers an item or permits a world write by itself. */
public final class ShelterStorageRelocation {
    static final int MAX_BUFFERS = 16;
    private static final int MAX_SLOTS = StorageStockSnapshot.MAX_SLOTS;
    private static final int STACK_DIGEST_LENGTH = 64;
    private static final int PLAN_BYTES_PER_SLOT = 64;

    public enum Failure { INVALID_SOURCE, INVALID_DESTINATION, CAPACITY, MEMORY_REFUSED }

    public record Site(NamespacedId kind, Cuboid footprint, int slots) {
        public Site {
            requireNonNull(kind);
            requireNonNull(footprint);
            if (slots <= 0 || slots > MAX_SLOTS || footprint.min().y() != footprint.max().y()
                    || !footprint.fitsVolume(2)) throw new IllegalArgumentException("Invalid trusted storage site");
        }
    }

    /** The native owner signs the entire serialized component set, not just the item ID. */
    public record Stack(NamespacedId item, int count, String componentsDigest) {
        public Stack {
            requireNonNull(item);
            requireNonNull(componentsDigest);
            if (count < 1 || componentsDigest.length() != STACK_DIGEST_LENGTH
                    || !componentsDigest.chars().allMatch(c -> c >= '0' && c <= '9' || c >= 'a' && c <= 'f')) {
                throw new IllegalArgumentException("Incomplete trusted storage stack");
            }
        }
    }

    /** Only complete, loaded and independently authorized storage may produce an observation. */
    public record Observation(Site site, List<Option<Stack>> slots) {
        public Observation {
            requireNonNull(site);
            if (slots.size() != site.slots()) throw new IllegalArgumentException("Incomplete storage observation");
            slots = List.copyOf(slots);
        }
    }

    /** Return each unchanged stack from this buffer slot to its original logical slot. */
    public record Transfer(int originalSlot, int buffer, int bufferSlot) {}

    public enum SlotState { UNCHANGED, APPLIED, DUPLICATED, MISSING, CONFLICT }

    /** Exact zero-copy logical slot proposal; never a write permit or automatic recovery decision. */
    public record SlotMove(Site source, int sourceSlot, Site target, int targetSlot, Stack expected) {
        public SlotMove {
            requireNonNull(source);
            requireNonNull(target);
            requireNonNull(expected);
            if (sourceSlot < 0 || sourceSlot >= source.slots() || targetSlot < 0 || targetSlot >= target.slots()
                    || source.footprint().intersects(target.footprint())) {
                throw new IllegalArgumentException("Invalid trusted storage transfer");
            }
        }

        public SlotState classify(Observation from, Observation to) {
            if (!source.equals(from.site()) || !target.equals(to.site())) return SlotState.CONFLICT;
            var old = from.slots().get(sourceSlot);
            var next = to.slots().get(targetSlot);
            if (old.isSomeAnd(expected::equals)) {
                if (next.isNone()) return SlotState.UNCHANGED;
                return next.isSomeAnd(expected::equals) ? SlotState.DUPLICATED : SlotState.CONFLICT;
            }
            if (old.isNone()) {
                if (next.isNone()) return SlotState.MISSING;
                return next.isSomeAnd(expected::equals) ? SlotState.APPLIED : SlotState.CONFLICT;
            }
            return SlotState.CONFLICT;
        }
    }

    /** Propose a move only from a known complete stack to a known empty slot. */
    public static Option<SlotMove> prepareSlotMove(Observation source, int sourceSlot, Observation target, int targetSlot) {
        if (sourceSlot < 0 || sourceSlot >= source.site().slots() || targetSlot < 0 || targetSlot >= target.site().slots()
                || source.site().footprint().intersects(target.site().footprint())
                || target.slots().get(targetSlot).isSome()) {
            return none();
        }
        return source.slots().get(sourceSlot).map(stack -> new SlotMove(source.site(), sourceSlot, target.site(), targetSlot, stack));
    }

    public record Plan(Observation original, Site restored, List<Site> buffers, List<Transfer> transfers) {
        public Plan {
            buffers = List.copyOf(buffers);
            transfers = List.copyOf(transfers);
        }

        /**
         * The caller supplies the number of physically confirmed outbound moves.
         * Never infer progress from inventory. Refuse changes anywhere in the
         * source or the temporary containers, not just at the next two slots.
         */
        public Option<SlotMove> nextToBuffer(int confirmed, Observation sourceNow, List<Observation> stored) {
            if (confirmed < 0 || confirmed >= transfers.size() || !original.site().equals(sourceNow.site())
                    || !matchesProgress(sourceNow, stored, confirmed, false)) return none();
            return moveToBuffer(confirmed);
        }

        /** Check the full post-move image. This supplies evidence only, never a save receipt or replay permit. */
        public boolean matchesBufferedMove(int confirmed, SlotMove pending, Observation sourceNow,
                List<Observation> stored) {
            return confirmed >= 0 && confirmed < transfers.size() && original.site().equals(sourceNow.site())
                    && moveToBuffer(confirmed).isSomeAnd(pending::equals)
                    && matchesProgress(sourceNow, stored, confirmed + 1, false);
        }

        /** Reconstruct a checkpoint address only. Live admission still requires complete observations. */
        Option<SlotMove> checkpointMove(int ordinal) {
            if (ordinal < 0 || ordinal >= 2 * transfers.size()) return none();
            return ordinal < transfers.size() ? moveToBuffer(ordinal) : moveToRestored(ordinal - transfers.size());
        }

        private Option<SlotMove> moveToBuffer(int confirmed) {
            var step = transfers.get(confirmed);
            return original.slots().get(step.originalSlot()).map(stack -> new SlotMove(original.site(),
                    step.originalSlot(), buffers.get(step.buffer()), step.bufferSlot(), stack));
        }

        /**
         * After the separately authorized swap of the empty original for an
         * identical outside footprint, return only the next unconfirmed stack.
         * A journal/save receipt for a return is independent of its outbound move.
         */
        public Option<SlotMove> nextToRestored(int confirmed, Observation destination, List<Observation> stored) {
            if (confirmed < 0 || confirmed >= transfers.size() || !restored.equals(destination.site())
                    || !matchesProgress(destination, stored, confirmed, true)) return none();
            return moveToRestored(confirmed);
        }

        /** Check the full post-move image. This supplies evidence only, never a save receipt or replay permit. */
        public boolean matchesRestoredMove(int confirmed, SlotMove pending, Observation destination,
                List<Observation> stored) {
            return confirmed >= 0 && confirmed < transfers.size() && restored.equals(destination.site())
                    && moveToRestored(confirmed).isSomeAnd(pending::equals)
                    && matchesProgress(destination, stored, confirmed + 1, true);
        }

        private Option<SlotMove> moveToRestored(int confirmed) {
            var step = transfers.get(confirmed);
            return original.slots().get(step.originalSlot()).map(stack -> new SlotMove(buffers.get(step.buffer()),
                    step.bufferSlot(), restored, step.originalSlot(), stack));
        }

        /** Require independently observed emptiness and every exact buffered item before removing the source. */
        public boolean canRemoveOriginal(Observation sourceNow, List<Observation> stored) {
            return original.site().equals(sourceNow.site()) && matchesProgress(sourceNow, stored, transfers.size(), false);
        }

        // Slots before the outbound cursor live in the buffers. On the return
        // leg, a prefix has moved back to original logical slot numbers.
        private boolean matchesProgress(Observation site, List<Observation> stored, int confirmed, boolean returning) {
            if (!matchingBuffers(stored)) return false;
            for (int i = 0; i < transfers.size(); i++) {
                var transfer = transfers.get(i);
                boolean inBuffer = returning ? i >= confirmed : i < confirmed;
                var expected = original.slots().get(transfer.originalSlot());
                var ownSlot = site.slots().get(transfer.originalSlot());
                var bufferSlot = stored.get(transfer.buffer()).slots().get(transfer.bufferSlot());
                if (inBuffer ? ownSlot.isSome() || !expected.equals(bufferSlot)
                        : bufferSlot.isSome() || !expected.equals(ownSlot)) return false;
            }
            int expectedBufferCount = returning ? transfers.size() - confirmed : confirmed;
            return present(site) == transfers.size() - expectedBufferCount
                    && stored.stream().mapToLong(Plan::present).sum() == expectedBufferCount;
        }

        /** Require the same kind, geometry and slot contents before removing any temporary storage. */
        public boolean canRemoveBuffers(Observation destination, List<Observation> emptied) {
            return restored.equals(destination.site()) && original.slots().equals(destination.slots())
                    && matchingBuffers(emptied) && emptied.stream().allMatch(Plan::empty);
        }

        private boolean matchingBuffers(List<Observation> observed) {
            if (observed.size() != buffers.size()) return false;
            for (int i = 0; i < buffers.size(); i++) {
                if (!buffers.get(i).equals(observed.get(i).site())) return false;
            }
            return true;
        }

        private static long present(Observation view) {
            return view.slots().stream().filter(Option::isSome).count();
        }

        private static boolean empty(Observation view) {
            return view.slots().stream().allMatch(Option::isNone);
        }
    }

    private ShelterStorageRelocation() {}

    /**
     * Both restored site and buffer candidates are independently approved,
     * empty placement envelopes. No existing chest is treated as spare
     * stock, no stacks are merged or split, and no partial plan is exposed.
     */
    public static Result<Plan, Failure> plan(Observation original, Cuboid work, Cuboid territory,
            Site restored, List<Site> candidates, MemoryBudget budget) {
        var source = original.site();
        if (!source.footprint().intersects(work) || !contains(territory, source.footprint())) {
            return err(Failure.INVALID_SOURCE);
        }
        if (!source.kind().equals(restored.kind()) || source.slots() != restored.slots()
                || source.footprint().volume() != restored.footprint().volume()
                || !outside(restored, source, work, territory) || candidates.size() > MAX_BUFFERS) {
            return err(Failure.INVALID_DESTINATION);
        }
        var admission = budget.reserve((long) PLAN_BYTES_PER_SLOT * (source.slots() + candidates.size()));
        if (admission.isErr()) return err(Failure.MEMORY_REFUSED);
        var scratch = admission.ok().toOptional().orElseThrow();
        try {
            var available = new ArrayList<Site>();
            for (var site : candidates) {
                if (!outside(site, source, work, territory) || site.footprint().intersects(restored.footprint())
                        || available.stream().anyMatch(other -> other.footprint().intersects(site.footprint()))) {
                    return err(Failure.INVALID_DESTINATION);
                }
                available.add(site);
            }
            available.sort(Comparator.comparingInt(Site::slots).reversed());
            var selected = new ArrayList<Site>();
            var transfers = new ArrayList<Transfer>();
            int nextSlot = 0;
            for (int slot = 0; slot < source.slots(); slot++) {
                if (original.slots().get(slot).isNone()) continue;
                if (selected.isEmpty() || nextSlot == selected.getLast().slots()) {
                    if (selected.size() == available.size()) return err(Failure.CAPACITY);
                    selected.add(available.get(selected.size()));
                    nextSlot = 0;
                }
                transfers.add(new Transfer(slot, selected.size() - 1, nextSlot++));
            }
            return ok(new Plan(original, restored, selected, transfers));
        } finally {
            scratch.close();
        }
    }

    private static boolean outside(Site site, Site original, Cuboid work, Cuboid territory) {
        return contains(territory, site.footprint()) && !work.intersects(site.footprint())
                && !original.footprint().intersects(site.footprint());
    }

    private static boolean contains(Cuboid outer, Cuboid inner) {
        return outer.contains(inner.min()) && outer.contains(inner.max());
    }
}
