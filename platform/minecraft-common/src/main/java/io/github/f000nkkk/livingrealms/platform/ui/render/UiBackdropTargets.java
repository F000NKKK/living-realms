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
        /** Factory owns rollback for any resource not returned successfully. */
        T create(int width, int height);
    }

    public record Targets<T>(UiBackdropPlan plan, T scene, T horizontal, T vertical) {}

    private final Thread owner = Thread.currentThread();
    private final MemoryBudget budget;
    private final Factory<T> factory;
    private MemoryScope scope;
    private MemoryReservation reservation;
    private Result<Targets<T>, MemoryError> cached;

    public UiBackdropTargets(MemoryBudget budget, Factory<T> factory) {
        this.budget = requireNonNull(budget);
        this.factory = requireNonNull(factory);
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
            T scene = scope.own(factory.create(plan.width(), plan.height()));
            T horizontal = scope.own(factory.create(plan.filterWidth(), plan.filterHeight()));
            T vertical = scope.own(factory.create(plan.filterWidth(), plan.filterHeight()));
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
