package io.github.f000nkkk.livingrealms.foundation.memory;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Immutable copied snapshot. Retirement and reclamation are explicit owner operations. */
public final class SharedIntSnapshot {

    private final Thread owner = Thread.currentThread();
    private final MemoryReservation reservation;
    private final Arena arena;
    private final int length;
    private MemorySegment data;
    private SharedSnapshotState state = SharedSnapshotState.OPEN;
    private int readers;

    private SharedIntSnapshot(MemoryReservation reservation, Arena arena, MemorySegment data, int length) {
        this.reservation = reservation;
        this.arena = arena;
        this.data = data;
        this.length = length;
    }

    /** Source must remain stable for the synchronous copy; no borrowed source escapes. */
    public static Result<SharedIntSnapshot, MemoryError> copyOf(
            MemoryBudget budget, MemoryBackend backend, IntColumn source) {
        requireNonNull(budget);
        requireNonNull(backend);
        requireNonNull(source);
        int length = source.length();
        return budget.reserve((long) length * Integer.BYTES).andThen(reservation -> {
            Arena arena = null;
            try {
                MemorySegment target;
                if (backend == MemoryBackend.NATIVE) {
                    arena = Arena.ofShared();
                    target = arena.allocate(ValueLayout.JAVA_INT, length);
                } else {
                    target = MemorySegment.ofArray(new int[length]);
                }
                for (int i = 0; i < length; i++) {
                    target.setAtIndex(ValueLayout.JAVA_INT, i, source.get(i));
                }
                return ok(new SharedIntSnapshot(reservation, arena, target.asReadOnly(), length));
            } catch (RuntimeException | Error failure) {
                if (arena != null) {
                    arena.close();
                }
                reservation.close();
                throw failure;
            }
        });
    }

    public int length() {
        return length;
    }

    public long byteSize() {
        return reservation.bytes();
    }

    public synchronized SharedSnapshotState state() {
        return state;
    }

    public synchronized int readerCount() {
        return readers;
    }

    /** Admission is serialized with retirement. A rejected admission never increments the count. */
    public synchronized Option<SharedIntLease> tryBorrow() {
        if (state != SharedSnapshotState.OPEN) {
            return none();
        }
        int next = Math.incrementExact(readers);
        var result = some(new SharedIntLease(this, data, length));
        readers = next;
        return result;
    }

    /** Prevents further admission; does not invalidate already borrowed readers. */
    public synchronized void retire() {
        checkOwner();
        if (state == SharedSnapshotState.OPEN) {
            state = SharedSnapshotState.RETIRED;
        }
    }

    /** Never waits for readers. Owner must retry at a later quiescent point if false is returned. */
    public synchronized boolean tryReclaim() {
        checkOwner();
        if (state == SharedSnapshotState.RECLAIMED) {
            return true;
        }
        if (state != SharedSnapshotState.RETIRED || readers != 0) {
            return false;
        }
        if (arena != null) {
            arena.close();
        }
        data = null;
        reservation.close();
        state = SharedSnapshotState.RECLAIMED;
        return true;
    }

    synchronized void releaseReader() {
        readers--;
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new WrongThreadException();
        }
    }
}
