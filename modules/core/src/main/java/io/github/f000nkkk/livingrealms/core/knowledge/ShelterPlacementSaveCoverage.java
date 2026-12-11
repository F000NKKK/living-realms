package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.Set;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/**
 * Detached coverage supplied by a trusted save authority for one exact
 * checkpoint. Coordinates are chunk coordinates, not block coordinates.
 * This value correlates completed saves; it cannot establish that a storage
 * provider actually flushed a chunk or that the caller has native authority.
 */
public record ShelterPlacementSaveCoverage(ShelterWorkReservations.AppliedCheckpoint checkpoint,
        Set<Chunk> chunks, boolean logicalSaved) {
    private static final int CHUNK_SIZE = 16;

    public record Chunk(NamespacedId dimension, int x, int z) {
        public Chunk {
            requireNonNull(dimension);
        }
    }

    public ShelterPlacementSaveCoverage {
        requireNonNull(checkpoint);
        chunks = Set.copyOf(chunks);
        if (chunks.size() > 2) {
            throw new IllegalArgumentException("Only the two placement chunks may be acknowledged");
        }
    }

    public static Chunk chunkAt(NamespacedId dimension, BlockPoint point) {
        requireNonNull(point);
        return new Chunk(dimension, Math.floorDiv(point.x(), CHUNK_SIZE), Math.floorDiv(point.z(), CHUNK_SIZE));
    }

    /** Require the exact live reference and exactly the necessary saved chunks. */
    public boolean covers(ShelterWorkReservations.AppliedCheckpoint current) {
        requireNonNull(current);
        if (checkpoint != current || !logicalSaved) {
            return false;
        }
        return chunks.equals(requiredChunks(current.intent()));
    }

    /** Exact physical chunk identities for the placed block and debited slot. */
    public static Set<Chunk> requiredChunks(ShelterPlacementIntent intent) {
        requireNonNull(intent);
        var target = chunkAt(intent.dimension(), intent.target());
        var source = chunkAt(intent.dimension(), intent.source());
        return target.equals(source) ? Set.of(target) : Set.of(target, source);
    }
}
