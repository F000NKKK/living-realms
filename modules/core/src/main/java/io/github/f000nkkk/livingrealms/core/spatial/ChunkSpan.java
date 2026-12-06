package io.github.f000nkkk.livingrealms.core.spatial;

import java.util.function.LongConsumer;

/** Inclusive horizontal chunk rectangle, derived without enumerating blocks. */
record ChunkSpan(int minX, int maxX, int minZ, int maxZ) {

    private static final int CHUNK_BLOCKS = 16;

    static ChunkSpan of(Cuboid bounds) {
        return new ChunkSpan(Math.floorDiv(bounds.min().x(), CHUNK_BLOCKS),
                Math.floorDiv(bounds.max().x(), CHUNK_BLOCKS),
                Math.floorDiv(bounds.min().z(), CHUNK_BLOCKS),
                Math.floorDiv(bounds.max().z(), CHUNK_BLOCKS));
    }

    /** Int block coordinates imply at most 2^28 chunks per axis. */
    long cells() {
        return ((long) maxX - minX + 1) * ((long) maxZ - minZ + 1);
    }

    /** Call only after checking the caller's enumeration limit. */
    void forEach(LongConsumer consumer) {
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                consumer.accept(((long) x << Integer.SIZE) | Integer.toUnsignedLong(z));
            }
        }
    }
}
