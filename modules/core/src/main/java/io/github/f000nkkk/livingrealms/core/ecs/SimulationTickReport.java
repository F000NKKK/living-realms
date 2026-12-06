package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;

import static java.util.Objects.requireNonNull;

/** Immutable owner-side report; eligible minus completed is skipped, not queued. */
public record SimulationTickReport(long tick, int eligiblePartitions, int reapedJobs,
        List<PartitionTick> completed, SimulationJobReport jobs) {

    public SimulationTickReport {
        completed = List.copyOf(completed);
        requireNonNull(jobs);
    }

    public record PartitionTick(PartitionRef partition, SystemTickReport report) {
        public PartitionTick {
            requireNonNull(partition);
            requireNonNull(report);
        }
    }
}
