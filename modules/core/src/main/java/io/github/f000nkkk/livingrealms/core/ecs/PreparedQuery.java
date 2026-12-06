package io.github.f000nkkk.livingrealms.core.ecs;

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

    /** Counts current live rows, including occupancy changes since the last execution. */
    public int count() {
        return storage.countMatchingChunks(matchingIds());
    }

    /** Copies current handles into caller-owned storage with preflight range validation. */
    public int copyHandles(long[] destination, int offset) {
        return storage.copyMatchingChunkHandles(matchingIds(), destination, offset);
    }
}
