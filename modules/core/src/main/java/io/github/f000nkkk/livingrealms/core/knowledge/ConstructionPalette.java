package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Cold bounded palette proposal for one semantic region, e.g. wall infill.
 * Input rows have distinct block IDs and a resolved, unambiguous material
 * family. The caller must aggregate authorized stock and validate native
 * block states. Nothing here reserves inventory or grants placement rights.
 */
public final class ConstructionPalette {

    public static final int MAX_CANDIDATES = 128;
    public static final int MAX_DEMAND = 4096;
    public static final int MAX_VARIANTS = 4;
    private static final int ACCENT_DIVISOR = 4;

    public enum Failure { INVALID_DEMAND, CAPACITY, DUPLICATE_BLOCK, INSUFFICIENT_STOCK }

    /** safe means admitted by the caller's functional and state-specific safety policy. */
    public record Candidate(NamespacedId block, NamespacedId family, Set<NamespacedId> tags,
            int available, boolean safe) {
        public Candidate {
            requireNonNull(block);
            requireNonNull(family);
            tags = Set.copyOf(tags);
            if (available < 0) {
                throw new IllegalArgumentException("Negative available stock");
            }
        }
    }

    public record Allocation(NamespacedId block, int count) {}

    private ConstructionPalette() {}

    /**
     * Match one material family and all requested functional/processing tags.
     * Choose the largest available base, breaking ties by stable block ID.
     * Accent budget is at most floor(demand/4), with at most three variants.
     * Insufficient stock under this style policy is a failure, never an
     * invitation to substitute another family or invent material.
     */
    public static Result<List<Allocation>, Failure> select(NamespacedId family,
            Set<NamespacedId> requiredTags, int demand, List<Candidate> candidates) {
        requireNonNull(family);
        requireNonNull(requiredTags);
        requireNonNull(candidates);
        if (demand <= 0 || demand > MAX_DEMAND) {
            return err(Failure.INVALID_DEMAND);
        }
        if (candidates.size() > MAX_CANDIDATES) {
            return err(Failure.CAPACITY);
        }
        var seen = new HashSet<NamespacedId>();
        var eligible = new ArrayList<Candidate>();
        for (var candidate : candidates) {
            if (!seen.add(candidate.block())) {
                return err(Failure.DUPLICATE_BLOCK);
            }
            if (candidate.safe() && candidate.available() > 0 && candidate.family().equals(family)
                    && candidate.tags().containsAll(requiredTags)) {
                eligible.add(candidate);
            }
        }
        if (eligible.isEmpty()) {
            return err(Failure.INSUFFICIENT_STOCK);
        }
        eligible.sort(Comparator.comparingInt(Candidate::available).reversed().thenComparing(Candidate::block));
        var base = eligible.getFirst();
        int remainingAccent = demand / ACCENT_DIVISOR;
        var accents = new ArrayList<Allocation>(MAX_VARIANTS - 1);
        for (int index = 1; index < Math.min(eligible.size(), MAX_VARIANTS); index++) {
            if (remainingAccent == 0) {
                break;
            }
            var variant = eligible.get(index);
            int count = Math.min(variant.available(), remainingAccent);
            accents.add(new Allocation(variant.block(), count));
            remainingAccent -= count;
        }
        int baseCount = demand - demand / ACCENT_DIVISOR + remainingAccent;
        if (base.available() < baseCount) {
            return err(Failure.INSUFFICIENT_STOCK);
        }
        var allocation = new ArrayList<Allocation>(MAX_VARIANTS);
        allocation.add(new Allocation(base.block(), baseCount));
        allocation.addAll(accents);
        return ok(List.copyOf(allocation));
    }
}
