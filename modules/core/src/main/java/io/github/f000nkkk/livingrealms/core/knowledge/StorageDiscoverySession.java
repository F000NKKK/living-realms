package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.foundation.memory.IntColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScopeState;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Owner-confined bounded discovery cursor, retaining coordinates, not inventory state. */
public final class StorageDiscoverySession implements AutoCloseable {

    private static final int COORDINATES = 3;
    private static final int Y_OFFSET = 1;
    private static final int Z_OFFSET = 2;
    public static final int MAX_SOURCES = StorageStockGroup.MAX_SOURCES;
    public static final int RESERVED_BYTES = MAX_SOURCES * COORDINATES * Integer.BYTES;

    public sealed interface Failure permits Admission, MemoryRejected, ScanRejected {}

    public enum Admission implements Failure { VOLUME, STALE, CAPACITY, COMPLETE, INCOMPLETE }

    public record MemoryRejected(MemoryError cause) implements Failure {}

    public record ScanRejected(StorageDiscovery.Failure cause) implements Failure {}

    public record Progress(int next, int total, int candidates) {}

    /** Historical coordinates, not a consistent live inventory snapshot. */
    public record Completed(SpatialZone zone, List<BlockPoint> candidates) {
        public Completed {
            candidates = List.copyOf(candidates);
        }
    }

    private final MemoryScope scope;
    private final IntColumn positions;
    private final SpatialZone expected;
    private final int total;
    private int next;
    private int count;
    private boolean busy;

    private StorageDiscoverySession(MemoryScope scope, IntColumn positions, SpatialZone expected) {
        this.scope = scope;
        this.positions = positions;
        this.expected = expected;
        this.total = (int) expected.definition().bounds().volume();
    }

    public static Result<StorageDiscoverySession, Failure> create(SpatialZone zone, MemoryBudget budget) {
        requireNonNull(zone);
        requireNonNull(budget);
        if (!zone.definition().bounds().fitsVolume(StorageDiscovery.MAX_VOLUME)) {
            return err(Admission.VOLUME);
        }
        var scope = new MemoryScope(budget, MemoryBackend.HEAP);
        boolean retained = false;
        try {
            var result = scope.allocateIntArray(MAX_SOURCES * COORDINATES)
                    .<Failure>mapErr(MemoryRejected::new)
                    .map(positions -> new StorageDiscoverySession(scope, positions, zone));
            retained = result.isOk();
            return result;
        } finally {
            if (!retained) {
                scope.close();
            }
        }
    }

    public Progress progress() {
        checkIdle();
        return new Progress(next, total, count);
    }

    /**
     * Authority must verify the exact expected zone, owner, revisions and
     * current visibility. It is checked before and after the loaded-only scan.
     * Failed pages never commit coordinates or cursor progress.
     */
    public Result<Progress, Failure> advance(int maxReads, Predicate<SpatialZone> authorized,
            StorageDiscovery.Reader reader) {
        checkIdle();
        requireNonNull(authorized);
        requireNonNull(reader);
        busy = true;
        try {
            if (!authorized.test(expected)) {
                return err(Admission.STALE);
            }
            if (next == total) {
                return err(Admission.COMPLETE);
            }
            return StorageDiscovery.scan(expected.definition().bounds(), next, maxReads, reader)
                    .<Failure>mapErr(ScanRejected::new)
                    .andThen(page -> {
                        if (!authorized.test(expected)) {
                            return err(Admission.STALE);
                        }
                        if (page.candidates().size() > MAX_SOURCES - count) {
                            return err(Admission.CAPACITY);
                        }
                        for (var point : page.candidates()) {
                            int offset = count * COORDINATES;
                            positions.set(offset, point.x());
                            positions.set(offset + Y_OFFSET, point.y());
                            positions.set(offset + Z_OFFSET, point.z());
                            count++;
                        }
                        next = page.next();
                        return ok(new Progress(next, total, count));
                    });
        } finally {
            busy = false;
        }
    }

    /** Only an authorized full scan can be detached; caller still revalidates physical blocks. */
    public Result<Completed, Failure> completed(Predicate<SpatialZone> authorized) {
        checkIdle();
        requireNonNull(authorized);
        busy = true;
        try {
            if (!authorized.test(expected)) {
                return err(Admission.STALE);
            }
            if (next != total) {
                return err(Admission.INCOMPLETE);
            }
            var candidates = new ArrayList<BlockPoint>(count);
            for (int index = 0; index < count; index++) {
                int offset = index * COORDINATES;
                candidates.add(new BlockPoint(positions.get(offset), positions.get(offset + Y_OFFSET),
                        positions.get(offset + Z_OFFSET)));
            }
            return ok(new Completed(expected, candidates));
        } finally {
            busy = false;
        }
    }

    @Override
    public void close() {
        if (busy) {
            throw new IllegalStateException("Cannot close during storage discovery");
        }
        scope.close();
    }

    private void checkIdle() {
        if (scope.state() != MemoryScopeState.OPEN) {
            throw new IllegalStateException("Storage discovery is closed");
        }
        if (busy) {
            throw new IllegalStateException("Reentrant storage discovery");
        }
    }
}
