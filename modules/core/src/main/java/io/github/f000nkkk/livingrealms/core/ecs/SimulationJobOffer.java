package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.function.Consumer;

import static java.util.Objects.requireNonNull;

/** One entity-bound detached proposal. The apply callback runs only on the owner. */
public record SimulationJobOffer(PartitionRef partition, ParallelIntTask task,
        EntityRef target, Consumer<EntityResultBatch.EntityResult> apply) {

    public SimulationJobOffer {
        requireNonNull(partition);
        requireNonNull(task);
        requireNonNull(target);
        requireNonNull(apply);
    }
}
