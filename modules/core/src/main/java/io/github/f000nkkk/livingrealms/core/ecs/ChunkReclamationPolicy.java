package io.github.f000nkkk.livingrealms.core.ecs;

/** Owner maintenance limits; ticks are logical simulation ticks, not wall-clock time. */
public record ChunkReclamationPolicy(long idleTicks, int reservePerArchetype, int maxInspections) {

    public ChunkReclamationPolicy {
        if (idleTicks < 0 || reservePerArchetype < 0 || maxInspections <= 0) {
            throw new IllegalArgumentException("Invalid chunk reclamation policy");
        }
    }
}
