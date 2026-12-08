package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCategory;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCode;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;
import io.github.f000nkkk.livingrealms.foundation.persistence.repository.RepositoryReader;
import io.github.f000nkkk.livingrealms.foundation.persistence.repository.VersionedEntity;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Owner-confined latest explicit evidence per zone in one world registry lifetime. */
public final class SampleRepository implements RepositoryReader<UUID, SpatialZone, SampleRepository.StoreError>,
        AutoCloseable {

    public enum StoreError implements StructuredError {
        CAPACITY("capacity", ErrorCategory.CAPACITY),
        STALE_REVISION("stale_revision", ErrorCategory.CONFLICT);

        private final ErrorDescriptor descriptor;

        StoreError(String key, ErrorCategory category) {
            descriptor = new ErrorDescriptor(new ErrorCode(LivingRealmsCore.MOD_ID + ":knowledge/" + key),
                    category, "error." + LivingRealmsCore.MOD_ID + ".knowledge." + key);
        }

        @Override
        public ErrorDescriptor descriptor() {
            return descriptor;
        }
    }

    private final Thread owner = Thread.currentThread();
    private final int capacity;
    private final Map<UUID, BlockSample> samples = new HashMap<>();
    private boolean closed;

    public SampleRepository(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Invalid trusted sample repository capacity");
        }
        this.capacity = capacity;
    }

    /**
     * A fresh, exclusively owned sample transfers only on success. On refusal
     * the caller must close it. A newer revision replaces and closes prior evidence.
     * The caller must not close or retain access to a transferred sample.
     */
    public Result<SpatialZone, StoreError> store(BlockSample sample) {
        checkOpen();
        requireNonNull(sample).checkOpen();
        var source = sample.source();
        var previous = samples.get(source.id());
        if (previous != null) {
            if (source.revision().compareTo(previous.source().revision()) <= 0) {
                return err(StoreError.STALE_REVISION);
            }
        } else if (samples.size() >= capacity) {
            return err(StoreError.CAPACITY);
        }
        Result<SpatialZone, StoreError> outcome = ok(source);
        if (previous != null) {
            previous.close();
        }
        samples.put(source.id(), sample);
        return outcome;
    }

    /** Immutable source metadata in deterministic archive order. Never transfers sample ownership. */
    public List<SpatialZone> provenance() {
        var ordered = new ArrayList<SpatialZone>(samples.size());
        for (var sample : archiveSamples()) {
            ordered.add(sample.source());
        }
        return List.copyOf(ordered);
    }

    /** Codec-only owner-confined borrowed references, ordered independently of insertion order. */
    List<BlockSample> archiveSamples() {
        checkOpen();
        var ordered = new ArrayList<>(samples.values());
        ordered.sort(Comparator.comparing(sample -> sample.source().id()));
        return ordered;
    }

    /** Archive frames must be unique, even when a duplicate has a newer revision. */
    Result<SpatialZone, StoreError> insertRestored(BlockSample sample) {
        checkOpen();
        if (samples.containsKey(sample.source().id())) {
            return err(StoreError.STALE_REVISION);
        }
        return store(sample);
    }

    /** Immutable metadata; caller enforces authorization. */
    @Override
    public Result<Option<VersionedEntity<UUID, SpatialZone>>, StoreError> find(UUID zone) {
        checkOpen();
        var sample = samples.get(requireNonNull(zone));
        if (sample == null) {
            return ok(none());
        }
        var source = sample.source();
        return ok(some(new VersionedEntity<>(source.id(), source, source.revision())));
    }

    public Option<SampleBlockState> stateAt(UUID zone, int index) {
        checkOpen();
        var sample = samples.get(requireNonNull(zone));
        if (sample == null || index < 0 || index >= sample.blockCount()) {
            return none();
        }
        return some(sample.stateAt(index));
    }

    public boolean remove(UUID zone) {
        checkOpen();
        var sample = samples.get(requireNonNull(zone));
        if (sample == null) {
            return false;
        }
        sample.close();
        samples.remove(zone);
        return true;
    }

    @Override
    public void close() {
        checkOwner();
        if (closed) {
            return;
        }
        for (var sample : samples.values()) {
            sample.close();
        }
        samples.clear();
        closed = true;
    }

    private void checkOpen() {
        checkOwner();
        if (closed) {
            throw new IllegalStateException("Sample repository is closed");
        }
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Sample repository belongs to another thread");
        }
    }
}
