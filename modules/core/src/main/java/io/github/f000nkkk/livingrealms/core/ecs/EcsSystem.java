package io.github.f000nkkk.livingrealms.core.ecs;

/** Trusted synchronous owner-local system body. Payload access follows its registered descriptor. */
@FunctionalInterface
public interface EcsSystem {

    void run(long tick, EcsStorage storage);
}
