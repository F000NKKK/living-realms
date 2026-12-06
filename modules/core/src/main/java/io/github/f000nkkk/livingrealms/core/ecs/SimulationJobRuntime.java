package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

/** Owned by SimulationRuntime; at most one retained proposal per bound partition. */
final class SimulationJobRuntime {

    private record Prepared(SimulationJobOffer offer, EntityResultBatch batch) {}
    private record Pending(Prepared prepared, ParallelSnapshotJob job) {}

    private final PartitionRegistry registry;
    private final Map<NamespacedId, Pending> pending = new LinkedHashMap<>();

    SimulationJobRuntime(PartitionRegistry registry) {
        this.registry = registry;
    }

    List<PartitionWorkDistributor.Dispatch> schedule(List<SimulationJobOffer> offers, int budget,
            Function<PartitionRef, EcsStorage> stores) {
        var prepared = new HashMap<NamespacedId, Prepared>();
        var requests = new ArrayList<PartitionWorkDistributor.Offer>(offers.size());
        for (var offer : offers) {
            var name = offer.partition().name();
            if (pending.containsKey(name)) {
                throw new IllegalStateException("Partition already has a pending proposal");
            }
            var store = stores.apply(offer.partition());
            var task = offer.task();
            var batch = store.prepareEntityResultBatch(task.expectedRevision(), task.key().tick(),
                    Map.of(task.key(), offer.target()));
            prepared.put(name, new Prepared(offer, batch));
            requests.add(new PartitionWorkDistributor.Offer(offer.partition(), task));
        }
        // Distributor validates duplicate names and bounds before submitting anything.
        var dispatched = registry.dispatchBackground(requests, budget);
        for (var dispatch : dispatched) {
            dispatch.outcome().match(job -> {
                var name = dispatch.offer().partition().name();
                pending.put(name, new Pending(prepared.get(name), job));
                return true;
            }, rejection -> false);
        }
        return dispatched;
    }

    boolean hasPending(PartitionRef ref) {
        var entry = pending.get(ref.name());
        return entry != null && entry.prepared().offer().partition().equals(ref);
    }

    void cancel(NamespacedId name) {
        var entry = pending.remove(name);
        if (entry != null) {
            entry.job().cancel();
        }
    }

    void cancelAll() {
        for (var entry : pending.values()) {
            entry.job().cancel();
        }
        pending.clear();
    }

    /**
     * Pending entries preserve admission order. Running entries do not block
     * ready entries behind them. Stale publications request cancellation;
     * physical worker accounting remains exclusively with the registry.
     */
    SimulationJobReport poll(int budget) {
        int merged = 0;
        int stale = 0;
        int unavailable = 0;
        var entries = pending.values().iterator();
        while (budget > 0 && entries.hasNext()) {
            var entry = entries.next();
            var batch = entry.prepared().batch();
            if (!batch.isCurrent()) {
                entry.job().cancel();
                stale++;
            } else if (!entry.job().isQuiescent()) {
                continue;
            } else if (batch.admitJob(entry.job()) != ParallelResultAdmission.ACCEPTED) {
                unavailable++;
            } else if (batch.merge(values -> entry.prepared().offer().apply().accept(values.getFirst()))
                    == ParallelMergeStatus.MERGED) {
                merged++;
            } else {
                stale++;
            }
            entries.remove();
            budget--;
        }
        return new SimulationJobReport(merged, stale, unavailable, pending.size());
    }
}
