package io.github.f000nkkk.livingrealms.core.ecs;

/** Trusted synchronous owner-local system body. Component access enforcement is a separate layer. */
@FunctionalInterface
public interface EcsSystem {

    void run(long tick, EcsStorage storage);
}
