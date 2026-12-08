package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCategory;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCode;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.persistence.repository.RepositoryReader;
import io.github.f000nkkk.livingrealms.foundation.persistence.repository.VersionedEntity;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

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

    public enum ProfileError {
        ZONE_UNAVAILABLE, STALE_ZONE, SAMPLE_UNAVAILABLE, STALE_SAMPLE, NO_COMPLETE_REPEAT, MEMORY_CAPACITY
    }

    private final Thread owner = Thread.currentThread();
    private final int capacity;
    private record Stored(BlockSample sample, int framedBytes) {}

    private final Map<UUID, Stored> samples = new HashMap<>();
    private final int archiveByteLimit;
    private int archiveBytes = KnowledgeArchiveCodec.MIN_BYTES;
    private boolean closed;

    public SampleRepository(int capacity) {
        this(capacity, 0);
    }

    /** Persistent repositories enforce the exact LRKR aggregate byte ceiling on publication. */
    public static SampleRepository persistent() {
        return persistent(KnowledgeArchiveCodec.MAX_BYTES);
    }

    static SampleRepository persistent(int byteLimit) {
        if (byteLimit < KnowledgeArchiveCodec.MIN_BYTES || byteLimit > KnowledgeArchiveCodec.MAX_BYTES) {
            throw new IllegalArgumentException("Invalid trusted archive byte limit");
        }
        return new SampleRepository(KnowledgeArchiveCodec.MAX_SAMPLES, byteLimit);
    }

    private SampleRepository(int capacity, int archiveByteLimit) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Invalid trusted sample repository capacity");
        }
        this.capacity = capacity;
        this.archiveByteLimit = archiveByteLimit;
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
            if (source.revision().compareTo(previous.sample().source().revision()) <= 0) {
                return err(StoreError.STALE_REVISION);
            }
        } else if (samples.size() >= capacity) {
            return err(StoreError.CAPACITY);
        }
        int framedBytes = 0;
        int previousBytes = previous == null ? 0 : previous.framedBytes();
        if (archiveByteLimit != 0) {
            var measured = SampleArchiveCodec.encodedSize(sample);
            if (!(measured.ok() instanceof io.github.f000nkkk.livingrealms.foundation.types.Some<Integer>(var bytes))) {
                return err(StoreError.CAPACITY);
            }
            framedBytes = Integer.BYTES + bytes;
            if (framedBytes > archiveByteLimit - archiveBytes + previousBytes) {
                return err(StoreError.CAPACITY);
            }
        }
        Result<SpatialZone, StoreError> outcome = ok(source);
        if (previous != null) {
            previous.sample().close();
        }
        samples.put(source.id(), new Stored(sample, framedBytes));
        archiveBytes += framedBytes - previousBytes;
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
        var ordered = new ArrayList<BlockSample>(samples.size());
        for (var stored : samples.values()) {
            ordered.add(stored.sample());
        }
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
        var source = sample.sample().source();
        return ok(some(new VersionedEntity<>(source.id(), source, source.revision())));
    }

    /**
     * Extract owned evidence for an authenticated owner and exact current zone revision.
     * The caller must supply the authoritative registry paired with this repository
     * for the current world session. Missing and foreign zones are indistinguishable.
     * Historical evidence is retained but cannot authorize a new profile.
     * The returned profile is caller-owned; the stored sample is never transferred.
     * This checks source metadata, not subsequent world changes or destination rights.
     */
    public Result<RepeatingSampleProfile, ProfileError> extractCurrentProfile(SpatialZoneRegistry zones,
            UUID actor, UUID zone, Revision expected, SampleRepeat.Axis axis, MemoryBudget budget) {
        checkOpen();
        requireNonNull(zones);
        requireNonNull(actor);
        requireNonNull(zone);
        requireNonNull(expected);
        requireNonNull(axis);
        requireNonNull(budget);
        if (!(zones.find(zone) instanceof Some<SpatialZone>(var current)) || !current.owner().equals(actor)) {
            return err(ProfileError.ZONE_UNAVAILABLE);
        }
        if (!current.revision().equals(expected)) {
            return err(ProfileError.STALE_ZONE);
        }
        var stored = samples.get(zone);
        if (stored == null) {
            return err(ProfileError.SAMPLE_UNAVAILABLE);
        }
        if (!stored.sample().source().equals(current)) {
            return err(ProfileError.STALE_SAMPLE);
        }
        return RepeatingSampleProfile.extract(stored.sample(), axis, budget)
                .mapErr(error -> switch (error) {
                    case NO_COMPLETE_REPEAT -> ProfileError.NO_COMPLETE_REPEAT;
                    case MEMORY_CAPACITY -> ProfileError.MEMORY_CAPACITY;
                });
    }

    public Option<SampleBlockState> stateAt(UUID zone, int index) {
        checkOpen();
        var sample = samples.get(requireNonNull(zone));
        if (sample == null || index < 0 || index >= sample.sample().blockCount()) {
            return none();
        }
        return some(sample.sample().stateAt(index));
    }

    public boolean remove(UUID zone) {
        checkOpen();
        var sample = samples.get(requireNonNull(zone));
        if (sample == null) {
            return false;
        }
        sample.sample().close();
        archiveBytes -= sample.framedBytes();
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
            sample.sample().close();
        }
        samples.clear();
        archiveBytes = KnowledgeArchiveCodec.MIN_BYTES;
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
