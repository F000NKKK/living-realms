package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;

/** Owner-local rotating admission policy, owned by a single partition registry. */
public final class PartitionWorkDistributor {

    public record Offer(PartitionRef partition, ParallelIntTask task) {
        public Offer {
            requireNonNull(partition);
            requireNonNull(task);
        }
    }

    public record Dispatch(Offer offer, Result<ParallelSnapshotJob, ParallelJobRejection> outcome) {
        public Dispatch {
            requireNonNull(offer);
            requireNonNull(outcome);
        }
    }

    private NamespacedId cursor;

    PartitionWorkDistributor() {}

    List<Dispatch> dispatch(PartitionRegistry registry, List<Offer> offers, int attemptBudget) {
        requireNonNull(offers);
        if (attemptBudget < 0 || offers.size() > registry.capacity()) {
            throw new IllegalArgumentException("Invalid partition dispatch bounds");
        }
        var ordered = new TreeMap<NamespacedId, Offer>();
        for (var offer : offers) {
            var name = offer.partition().name();
            if (ordered.putIfAbsent(name, offer) != null) {
                throw new IllegalArgumentException("Multiple offers for one partition name");
            }
        }
        registry.reapBackgroundJobs();
        int count = Math.min(attemptBudget, ordered.size());
        var dispatched = new ArrayList<Dispatch>(count);
        var visited = cursor;
        boolean globalFull = false;
        for (int index = 0; index < count; index++) {
            var next = visited == null ? ordered.firstKey() : ordered.higherKey(visited);
            if (next == null) {
                next = ordered.firstKey();
            }
            var offer = ordered.get(next);
            var outcome = registry.submitBackground(offer.partition(), offer.task());
            visited = next;
            // Keep the first globally deferred offer next in line for the next
            // call, even if this call reports rejection for the entire suffix.
            if (outcome.isErrAnd(error -> error == ParallelJobRejection.GLOBAL_FULL)) {
                globalFull = true;
            }
            if (!globalFull) {
                cursor = next;
            }
            dispatched.add(new Dispatch(offer, outcome));
        }
        return List.copyOf(dispatched);
    }
}
