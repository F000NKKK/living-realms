package io.github.f000nkkk.livingrealms.core.ecs;

/** Terminal result dispositions this tick; pending counts retained runtime proposals. */
public record SimulationJobReport(int merged, int stale, int unavailable, int pending) {}
