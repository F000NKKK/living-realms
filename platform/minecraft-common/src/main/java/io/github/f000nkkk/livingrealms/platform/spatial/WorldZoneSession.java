package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import io.github.f000nkkk.livingrealms.foundation.types.Err;

import static java.util.Objects.requireNonNull;

/** One world-owned zone registry. Startup and save are explicit blocking lifecycle operations. */
public final class WorldZoneSession implements AutoCloseable {

    private final Path path;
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
                new MemoryBudget(SpatialZoneRegistry.indexMemoryBytes(capacity)));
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

    public int zoneCount() { return registry.zoneCount(); }

    public Revision revision() { return registry.revision(); }

    public boolean isDirty() {
        return !registry.revision().equals(savedRevision);
    }

    record Checkpoint(Path path, ZoneArchive archive) {}

    /** Immutable record list; no live registry or index escapes the owner. */
    Option<Checkpoint> prepareCheckpoint() {
        return isDirty() ? some(new Checkpoint(path, registry.archive())) : none();
    }

    /** A stale completion must not clear a newer registry revision. */
    void acknowledgeCheckpoint(Checkpoint checkpoint) {
        if (registry.revision().equals(checkpoint.archive().revision())) {
            savedRevision = checkpoint.archive().revision();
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
