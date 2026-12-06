package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.function.Consumer;

/**
 * Reusable owner-local query plan. Caches matching chunk IDs, not entity rows or
 * arena references. The caller owns its lifetime; no global query registry is needed.
 */
public final class PreparedQuery {

    private static final long UNINITIALIZED_REVISION = -1L;

    private final EcsStorage storage;
    private final QuerySpecification specification;
    private long revision = UNINITIALIZED_REVISION;
    private int[] ids;

    PreparedQuery(EcsStorage storage, QuerySpecification specification) {
        this.storage = storage;
        this.specification = specification;
    }

    private int[] matchingIds() {
        long current = storage.queryRevision();
        if (revision != current) {
            ids = storage.matchingChunkIds(specification);
            revision = current;
        }
        return ids;
    }

    /**
     * Visits each nonempty matching chunk once in unspecified order. Component
     * writes are allowed; structural changes and nested traversals are forbidden.
     * Each view expires when its callback returns or throws.
     */
    public void forEachChunk(Consumer<QueryChunk> visitor) {
        storage.visitMatchingChunks(matchingIds(), visitor);
    }

    /** Counts current live rows, including occupancy changes since the last execution. */
    public int count() {
        return storage.countMatchingChunks(matchingIds());
    }

    /** Copies current handles into caller-owned storage with preflight range validation. */
    public int copyHandles(long[] destination, int offset) {
        return storage.copyMatchingChunkHandles(matchingIds(), destination, offset);
    }
}
