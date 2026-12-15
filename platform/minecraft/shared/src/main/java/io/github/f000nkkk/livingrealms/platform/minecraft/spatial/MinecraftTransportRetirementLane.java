package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;
import java.util.concurrent.Executor;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.foundation.async.SingleFlight;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;

import static java.util.Objects.requireNonNull;

/**
 * One owner-confined retirement flight per world. No unbounded queue and no native
 * world references captured by the worker. The real host must supply exclusive
 * SavedData write exclusion and authenticated custody, including after a restart.
 */
final class MinecraftTransportRetirementLane implements AutoCloseable {
    // Conservative logical reservation for bounded NBT, decoded checkpoint,
    // validation domain, journal readback and temporary allocation. Measure before
    // enabling runtime admission; this is not a measured JVM heap bound.
    static final long RESERVATION_BYTES = 192L * 1024 * 1024;

    enum Status { IDLE, WAITING, RETIRED, RETRY, STALE, FAILED }

    record Outcome(Status status, Optional<RuntimeException> failure) {
        Outcome(Status status) {
            this(status, Optional.empty());
        }
    }

    /**
     * Owner-only custody lease. With the native SavedData executor, physical
     * archive writers are excluded for the detached operation by its write-chain
     * barrier, not by this lease. The lease retains live custody and membership
     * until observation, even if authorization is withdrawn. Other executors
     * require the host to provide equivalent physical exclusion.
     */
    interface SaveLease extends AutoCloseable {
        boolean isCurrent();
        @Override void close();
    }

    private record Pending(MinecraftTransportRetirement retirement, SaveLease lease, MemoryReservation memory) {
        void release() {
            try {
                lease.close();
            } finally {
                memory.close();
            }
        }
    }

    private final Thread owner = Thread.currentThread();
    private final CitizenTransportOrders orders;
    private final MemoryBudget memory;
    private final DirectorySync sync;
    private final SingleFlight<Optional<CitizenTransportJournal.CleanupReceipt>> flight;
    private final Executor executor;
    private Pending pending;
    private boolean closed;

    MinecraftTransportRetirementLane(CitizenTransportOrders orders, MemoryBudget memory, DirectorySync sync) {
        this(orders, memory, sync, Thread::startVirtualThread);
    }

    MinecraftTransportRetirementLane(CitizenTransportOrders orders, MemoryBudget memory, DirectorySync sync,
            Executor executor) {
        this.orders = requireNonNull(orders);
        this.memory = requireNonNull(memory);
        this.sync = requireNonNull(sync);
        this.executor = requireNonNull(executor);
        flight = new SingleFlight<>(executor);
    }

    /** Refusal leaves lease ownership with the caller; acceptance transfers it to the lane. */
    boolean tryStart(MinecraftTransportRetirement retirement, SaveLease lease) {
        checkOwner();
        requireNonNull(retirement);
        requireNonNull(lease);
        if (closed || pending != null || !retirement.isCurrent(orders) || !lease.isCurrent()
                || (executor instanceof MinecraftSavedDataLane nativeLane && !nativeLane.isReady())) {
            return false;
        }
        var reservation = memory.reserve(RESERVATION_BYTES).ok().toOptional().orElse(null);
        if (reservation == null) {
            return false;
        }
        try {
            var cleanup = retirement.cleanup();
            var host = sync;
            // Do not capture the owner lane, lease or domain in the I/O callback.
            if (!flight.submit(() -> {
                try {
                    return cleanup.run(host);
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            })) {
                reservation.close();
                return false;
            }
            pending = new Pending(retirement, lease, reservation);
            return true;
        } catch (RuntimeException | Error failure) {
            reservation.close();
            throw failure;
        }
    }

    /** One nonblocking owner observation. Failed or stale work never frees logical custody. */
    Outcome poll() {
        checkOwner();
        if (pending == null) {
            return new Outcome(Status.IDLE);
        }
        Optional<CitizenTransportJournal.CleanupReceipt> result;
        try {
            var observed = flight.poll().toOptional();
            if (observed.isEmpty()) {
                return new Outcome(Status.WAITING);
            }
            result = observed.orElseThrow();
        } catch (RuntimeException failure) {
            releasePending();
            return new Outcome(Status.FAILED, Optional.of(failure));
        }
        try {
            if (!pending.lease().isCurrent() || !pending.retirement().isCurrent(orders)) {
                return new Outcome(Status.STALE);
            }
            if (result.isEmpty()) {
                return new Outcome(Status.RETRY);
            }
            return new Outcome(pending.retirement().finish(orders, result.orElseThrow())
                    ? Status.RETIRED : Status.STALE);
        } catch (RuntimeException failure) {
            return new Outcome(Status.FAILED, Optional.of(failure));
        } finally {
            releasePending();
        }
    }

    /** Drain accepted I/O on shutdown; never consume a retirement receipt during teardown. */
    @Override public void close() {
        checkOwner();
        closed = true;
        if (pending != null) {
            try {
                flight.await();
            } finally {
                releasePending();
            }
        }
    }

    private void releasePending() {
        var current = pending;
        pending = null;
        current.release();
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Transport retirement lane belongs to another thread");
        }
    }
}
