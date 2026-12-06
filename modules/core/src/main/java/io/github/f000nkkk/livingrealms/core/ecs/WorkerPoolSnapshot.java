package io.github.f000nkkk.livingrealms.core.ecs;

/** Approximate executor counters, not a synchronization or reclamation condition. */
public record WorkerPoolSnapshot(int activeWorkers, int queuedTasks, long completedTasks) {}
