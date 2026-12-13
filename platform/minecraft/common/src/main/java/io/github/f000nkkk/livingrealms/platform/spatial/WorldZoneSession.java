package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.function.Function;

import io.github.f000nkkk.livingrealms.core.knowledge.RepeatingSampleProfile;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepeat;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleProvenance;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepository;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneArchive;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneArchiveFile;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneType;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneMutationError;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.ProcessMemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import io.github.f000nkkk.livingrealms.foundation.types.Err;

import static java.util.Objects.requireNonNull;

/** One world-owned zone registry. Startup and save are explicit blocking lifecycle operations. */
public final class WorldZoneSession implements AutoCloseable {

    private static final long CHECKPOINT_HEADER_BYTES = 64;
    private static final long CHECKPOINT_RECORD_BYTES = 256;

    private final Path path;

    Path archiveDirectory() { return path.toAbsolutePath().normalize().getParent(); }
    private final SpatialZoneRegistry registry;
    private Revision savedRevision;

    private WorldZoneSession(Path path, SpatialZoneRegistry registry, Revision savedRevision) {
        this.path = path;
        this.registry = registry;
        this.savedRevision = savedRevision;
    }

    public static WorldZoneSession open(Path path, Map<NamespacedId, Cuboid> dimensions,
            Map<NamespacedId, ZoneType> types, int capacity, long maxVolume) throws IOException {
        return open(path, dimensions, types, capacity, maxVolume,
                ProcessMemoryBudget.child(SpatialZoneRegistry.indexMemoryBytes(capacity)));
    }

    /** Shares logical storage accounting with other world-owned subsystems. */
    public static WorldZoneSession open(Path path, Map<NamespacedId, Cuboid> dimensions,
            Map<NamespacedId, ZoneType> types, int capacity, long maxVolume,
            MemoryBudget budget) throws IOException {
        requireNonNull(path);
        requireNonNull(budget);
        ZoneArchive archive;
        try {
            archive = ZoneArchiveFile.load(path);
        } catch (NoSuchFileException missing) {
            return fromRegistry(path, SpatialZoneRegistry.create(dimensions, types, capacity, maxVolume, budget),
                    Revision.INITIAL);
        }
        return fromRegistry(path, SpatialZoneRegistry.restore(archive, dimensions, types, capacity, maxVolume, budget),
                archive.revision());
    }

    private static WorldZoneSession fromRegistry(Path path, Result<SpatialZoneRegistry, ZoneMutationError> result,
            Revision revision) throws IOException {
        return switch (result) {
            case io.github.f000nkkk.livingrealms.foundation.types.Ok(var registry) ->
                    new WorldZoneSession(path, registry, revision);
            case Err(var error) -> throw new IOException("World zone registry rejected: " + error);
        };
    }

    public PlayerZoneAccess access(UUID player, NamespacedId dimension) {
        registry.revision();
        return new PlayerZoneAccess(registry, player, dimension);
    }

    /** Validate staged knowledge on the authoritative world owner. */
    public Result<List<SampleProvenance.Entry>, SampleProvenance.Failure> inspectKnowledge(SampleRepository samples) {
        return SampleProvenance.inspect(samples, registry);
    }

    Result<RepeatingSampleProfile, SampleRepository.ProfileError> extractCurrentProfile(
            SampleRepository repository, UUID actor, RealmZoneTargets.Target target,
            SampleRepeat.Axis axis, MemoryBudget budget) {
        return repository.extractCurrentProfile(registry, actor, target.id(), target.revision(), axis, budget);
    }

    public int zoneCount() { return registry.zoneCount(); }

    public Revision revision() { return registry.revision(); }

    public boolean isDirty() {
        return !registry.revision().equals(savedRevision);
    }

    /**
     * Logical admission charge for the detached immutable record graph and list.
     * This is a conservative policy estimate, not a measured JVM object size.
     */
    public static long checkpointMemoryBytes(int zoneCount) {
        if (zoneCount < 0) {
            throw new IllegalArgumentException("Negative zone checkpoint count");
        }
        return CHECKPOINT_HEADER_BYTES + CHECKPOINT_RECORD_BYTES * zoneCount;
    }

    /** Detached payload belongs to one worker; write and close cannot overlap. */
    static final class Checkpoint implements AutoCloseable {
        private final Path path;
        private final MemoryReservation reservation;
        private final Revision revision;
        private SaveAction action;

        @FunctionalInterface
        interface ArchiveWriter<T> {
            void write(Path path, T archive) throws IOException;
        }

        @FunctionalInterface
        private interface SaveAction {
            void write(Path path) throws IOException;
        }

        private Checkpoint(Path path, Revision revision, SaveAction action, MemoryReservation reservation) {
            this.path = path;
            this.revision = revision;
            this.action = action;
            this.reservation = reservation;
        }

        static Checkpoint capture(Path path, MemoryReservation reservation, Supplier<ZoneArchive> snapshot) {
            return capture(path, reservation, snapshot, ZoneArchive::revision, ZoneArchiveFile::save);
        }

        static <T> Checkpoint capture(Path path, MemoryReservation reservation, Supplier<T> snapshot,
                Function<T, Revision> revision, ArchiveWriter<T> writer) {
            boolean retained = false;
            try {
                requireNonNull(path);
                var archive = requireNonNull(snapshot.get());
                var value = new Checkpoint(path, revision.apply(archive),
                        target -> writer.write(target, archive), reservation);
                retained = true;
                return value;
            } finally {
                if (!retained) {
                    reservation.close();
                }
            }
        }

        synchronized Revision write() throws IOException {
            if (action == null) {
                throw new IllegalStateException("Zone checkpoint is closed");
            }
            action.write(path);
            return revision;
        }

        @Override
        public synchronized void close() {
            // Drop the detached record graph before releasing its admission charge.
            action = null;
            reservation.close();
        }
    }

    /** Reserve before copying the record list. Only immutable zone records cross the owner boundary. */
    Result<Option<Checkpoint>, MemoryError> prepareCheckpoint(MemoryBudget budget) {
        requireNonNull(budget);
        if (!isDirty()) {
            return ok(none());
        }
        return budget.reserve(checkpointMemoryBytes(zoneCount()))
                .map(reservation -> some(Checkpoint.capture(path, reservation, registry::archive)));
    }

    /** A stale completion must not clear a newer registry revision. */
    void acknowledgeCheckpoint(Revision revision) {
        if (registry.revision().equals(revision)) {
            savedRevision = revision;
        }
    }

    /** Closing releases query storage; saving remains an explicit operation. */
    @Override
    public void close() {
        registry.close();
    }

    /**
     * Checkpoint the authoritative zones first. If that fails, knowledge must not
     * advance beyond the persisted zone watermark. A subsequent knowledge failure
     * leaves its dirty flag set for the next checkpoint.
     */
    public void save(SampleCaptureService knowledge, Path knowledgePath) throws IOException {
        requireNonNull(knowledge);
        requireNonNull(knowledgePath);
        save();
        if (knowledge.save(knowledgePath) instanceof Err(var failure)) {
            throw new IOException("Cannot save Living Realms knowledge: " + failure);
        }
    }

    /** The dirty watermark advances only after successful replacement. */
    public void save() throws IOException {
        if (isDirty()) {
            var archive = registry.archive();
            ZoneArchiveFile.save(path, archive);
            savedRevision = archive.revision();
        }
    }
}
