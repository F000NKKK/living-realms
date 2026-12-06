package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.function.IntUnaryOperator;

/**
 * Synchronous detached computation. The reader is borrowed only for this call;
 * kernels must not retain it, delegate it to another thread or mutate game state.
 */
@FunctionalInterface
public interface IntSnapshotKernel {

    long compute(int length, IntUnaryOperator readAt);
}
