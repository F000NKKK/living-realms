package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneArchive;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneArchiveFile;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneType;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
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
        requireNonNull(path);
        ZoneArchive archive;
        try {
            archive = ZoneArchiveFile.load(path);
        } catch (NoSuchFileException missing) {
            return new WorldZoneSession(path,
                    new SpatialZoneRegistry(dimensions, types, capacity, maxVolume), Revision.INITIAL);
        }
        var restored = SpatialZoneRegistry.restore(archive, dimensions, types, capacity, maxVolume);
        return switch (restored) {
            case io.github.f000nkkk.livingrealms.foundation.types.Ok(var registry) ->
                    new WorldZoneSession(path, registry, archive.revision());
            case Err(var error) -> throw new IOException("Saved zones rejected: " + error);
        };
    }

    public PlayerZoneAccess access(UUID player, NamespacedId dimension) {
        registry.revision();
        return new PlayerZoneAccess(registry, player, dimension);
    }

    public boolean isDirty() {
        return !registry.revision().equals(savedRevision);
    }

    /** Closing releases query storage; saving remains an explicit operation. */
    @Override
    public void close() {
        registry.close();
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
