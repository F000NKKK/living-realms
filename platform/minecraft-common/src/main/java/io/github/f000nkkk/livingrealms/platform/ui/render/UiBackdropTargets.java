package io.github.f000nkkk.livingrealms.platform.ui.render;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** One render-thread generation. Targets are borrowed only until replacement or release. */
public final class UiBackdropTargets<T extends AutoCloseable> implements AutoCloseable {
    @FunctionalInterface
    public interface Factory<T> {
        /**
         * Construct an inert, distinct wrapper only. No external allocation is permitted
         * until the wrapper has been registered in the generation scope.
         */
        T create(int width, int height);
    }

    @FunctionalInterface
    public interface Initializer<T> {
        /** May partially allocate. The registered wrapper must support cleanup after failure. */
        void initialize(T target, int width, int height);
    }

    public record Targets<T>(UiBackdropPlan plan, T scene, T horizontal, T vertical) {}

    private final Thread owner = Thread.currentThread();
    private final MemoryBudget budget;
    private final Factory<T> factory;
    private final Initializer<T> initializer;
    private MemoryScope scope;
    private MemoryReservation reservation;
    private Result<Targets<T>, MemoryError> cached;

    public UiBackdropTargets(MemoryBudget budget, Factory<T> factory, Initializer<T> initializer) {
        this.budget = requireNonNull(budget);
        this.factory = requireNonNull(factory);
        this.initializer = requireNonNull(initializer);
    }

    /**
     * Render-owner preflight before starting a new generation, including on a replacement
     * renderer. A previous generation's uncertain charge is not reclaimed by object GC.
     * The actual allocation still reserves against a child of this same LRMS budget.
     */
    public static boolean generationAvailable(MemoryBudget clientBudget) {
        return requireNonNull(clientBudget).reservedBytes() == 0;
    }

    /** The caller must retire all deferred GPU references before changing dimensions. */
    public Result<Targets<T>, MemoryError> prepare(UiBackdropPlan plan) {
        checkOwner();
        requireNonNull(plan);
        if (cached != null && cached.isOkAnd(targets -> targets.plan().equals(plan))) {
            return cached;
        }
        close();
        return budget.reserve(plan.bytes()).andThen(charge -> allocate(plan, charge));
    }

    private Result<Targets<T>, MemoryError> allocate(UiBackdropPlan plan, MemoryReservation charge) {
        reservation = charge;
        try {
            scope = new MemoryScope(budget);
            T scene = allocateTarget(plan.width(), plan.height());
            T horizontal = allocateTarget(plan.filterWidth(), plan.filterHeight());
            T vertical = allocateTarget(plan.filterWidth(), plan.filterHeight());
            cached = ok(new Targets<>(plan, scene, horizontal, vertical));
            return cached;
        } catch (RuntimeException | Error failure) {
            try {
                close();
            } catch (RuntimeException | Error cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private T allocateTarget(int width, int height) {
        // If ownership registration itself fails, the inert wrapper has no GPU allocation.
        T target = scope.own(factory.create(width, height));
        initializer.initialize(target, width, height);
        return target;
    }

    /** Release in reverse allocation order; retain LRMS charge if physical release is uncertain. */
    @Override
    public void close() {
        checkOwner();
        cached = null;
        if (scope != null) {
            scope.close();
            scope = null;
        }
        if (reservation != null) {
            reservation.close();
            reservation = null;
        }
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Backdrop resources belong to the render thread");
        }
    }
}
