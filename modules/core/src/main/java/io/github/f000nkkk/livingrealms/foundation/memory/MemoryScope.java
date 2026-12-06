package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Confined ownership scope. All operations, including close, belong to its creating thread. */
public final class MemoryScope implements AutoCloseable {

    private final Thread owner = Thread.currentThread();
    private final MemoryBudget budget;
    private final MemoryBackend backend;
    private final List<AutoCloseable> resources = new ArrayList<>();
    private MemoryScopeState state = MemoryScopeState.OPEN;

    public MemoryScope(MemoryBudget budget) {
        this(budget, MemoryBackend.NATIVE);
    }

    public MemoryScope(MemoryBudget budget, MemoryBackend backend) {
        this.budget = requireNonNull(budget);
        this.backend = requireNonNull(backend);
    }

    public MemoryBackend backend() {
        return backend;
    }

    public MemoryScopeState state() {
        checkOwner();
        return state;
    }

    /** Registers exclusively owned resources once. Ownership transfers only on successful return. */
    public <T extends AutoCloseable> T own(T resource) {
        checkOpen();
        requireNonNull(resource);
        for (var existing : resources) {
            if (existing == resource) {
                throw new IllegalArgumentException("Resource already owned by this scope");
            }
        }
        if (resource == this) {
            throw new IllegalArgumentException("Scope cannot own itself");
        }
        resources.add(resource);
        return resource;
    }

    /** Child shares the accounting budget and is closed before earlier parent resources. */
    public MemoryScope child() {
        checkOpen();
        return own(new MemoryScope(budget, backend));
    }

    /** Child has its own ceiling and charges the entire ancestor budget chain. */
    public MemoryScope child(long capacityBytes) {
        checkOpen();
        return own(new MemoryScope(budget.child(capacityBytes), backend));
    }

    /** Budget is released only after the owned column successfully closes. */
    public Result<IntColumn, MemoryError> allocateIntArray(int length) {
        return allocateIntArray(length, count -> MemoryAllocator.allocateInt(backend, count));
    }

    Result<IntColumn, MemoryError> allocateIntArray(
            int length, java.util.function.IntFunction<? extends OwnedIntColumn> allocator) {
        checkOpen();
        requireNonNull(allocator);
        if (length <= 0) {
            return err(new InvalidMemorySize((long) length * Integer.BYTES));
        }
        return budget.reserve((long) length * Integer.BYTES).andThen(reservation -> {
            OwnedIntColumn array;
            try {
                array = requireNonNull(allocator.apply(length));
            } catch (RuntimeException | Error failure) {
                reservation.close();
                throw failure;
            }
            try {
                Result<IntColumn, MemoryError> outcome = ok(new ScopedIntColumn(array));
                own(() -> {
                    array.close();
                    reservation.close();
                });
                return outcome;
            } catch (RuntimeException | Error failure) {
                try {
                    array.close();
                    reservation.close();
                } catch (RuntimeException | Error cleanup) {
                    failure.addSuppressed(cleanup);
                }
                throw failure;
            }
        });
    }

    /** Native scratch storage is explicitly selected regardless of the primitive column backend. */
    public Result<LinearAllocator, MemoryError> allocateScratch(int capacityBytes) {
        return allocateScratch(capacityBytes, LinearAllocator::new);
    }

    Result<LinearAllocator, MemoryError> allocateScratch(
            int capacityBytes, java.util.function.IntFunction<LinearAllocator> allocator) {
        checkOpen();
        requireNonNull(allocator);
        return budget.reserve(capacityBytes).andThen(reservation -> {
            LinearAllocator scratch;
            try {
                scratch = requireNonNull(allocator.apply(capacityBytes));
            } catch (RuntimeException | Error failure) {
                reservation.close();
                throw failure;
            }
            try {
                Result<LinearAllocator, MemoryError> outcome = ok(scratch);
                own(() -> {
                    scratch.closeOwned();
                    reservation.close();
                });
                return outcome;
            } catch (RuntimeException | Error failure) {
                try {
                    scratch.closeOwned();
                    reservation.close();
                } catch (RuntimeException | Error cleanup) {
                    failure.addSuppressed(cleanup);
                }
                throw failure;
            }
        });
    }

    /** Persistent native columns share one budgeted allocation and scope lifetime. */
    public Result<ArenaStorage, MemoryError> allocateArena(int capacityBytes) {
        return allocateScratch(capacityBytes).map(ArenaStorage::new);
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new WrongThreadException();
        }
    }

    private void checkOpen() {
        checkOwner();
        if (state != MemoryScopeState.OPEN) {
            throw new IllegalStateException("Memory scope is not open");
        }
    }

    /**
     * Releases resources in reverse registration order. A failure prevents claiming CLOSED;
     * independent resources still receive cleanup. Failed resources are retained for diagnosis.
     */
    @Override
    public void close() {
        checkOwner();
        if (state == MemoryScopeState.CLOSED) {
            return;
        }
        if (state != MemoryScopeState.OPEN) {
            throw new IllegalStateException("Memory scope cannot close in its current state");
        }
        state = MemoryScopeState.CLOSING;
        try {
            var failures = new ArrayList<Throwable>();
            for (int i = resources.size() - 1; i >= 0; i--) {
                try {
                    resources.get(i).close();
                    resources.remove(i);
                } catch (Exception failure) {
                    failures.add(failure);
                }
            }
            if (!failures.isEmpty()) {
                throw new MemoryScopeCloseException(failures);
            }
            state = MemoryScopeState.CLOSED;
        } finally {
            if (state == MemoryScopeState.CLOSING) {
                state = MemoryScopeState.FAILED;
            }
        }
    }
}
