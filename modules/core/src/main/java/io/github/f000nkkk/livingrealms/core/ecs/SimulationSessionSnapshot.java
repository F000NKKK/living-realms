package io.github.f000nkkk.livingrealms.core.ecs;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudgetSnapshot;

/** Owner-local structural observation plus concurrent worker estimates. */
public record SimulationSessionSnapshot(MemoryBudgetSnapshot memory, int registeredPartitions,
        int activePartitions, int drainingPartitions, long entities, long chunks,
        int trackedJobs, int jobCapacity, WorkerPoolSnapshot workers,
        boolean stopping, boolean closed, boolean failed) {}
