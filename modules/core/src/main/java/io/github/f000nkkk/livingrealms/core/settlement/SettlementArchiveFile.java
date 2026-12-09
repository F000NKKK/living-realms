package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Map;

import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneArchive;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneArchiveFile;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneMutationError;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;

/** Separate trusted settlement archive; blocking I/O outside normal simulation ticks. */
public final class SettlementArchiveFile {

    private SettlementArchiveFile() {}

    /** Only actual absence permits an empty registry. Corrupt archives are never reset. */
    public static Result<SettlementRegistry, ZoneMutationError> open(Path path,
            Map<NamespacedId, Cuboid> dimensions, int capacity, MemoryBudget budget) throws IOException {
        requireNonNull(path);
        ZoneArchive archive;
        try {
            archive = ZoneArchiveFile.load(path);
        } catch (NoSuchFileException missing) {
            return SettlementRegistry.create(dimensions, capacity, budget);
        }
        return SettlementRegistry.restore(archive, dimensions, capacity, budget);
    }

    /** Detached owner-captured archive; reuse the versioned CRC and atomic writer. */
    public static void save(Path path, ZoneArchive archive) throws IOException {
        ZoneArchiveFile.save(requireNonNull(path), requireNonNull(archive));
    }
}
