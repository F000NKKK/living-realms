package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan.Observation;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.ByteColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.IntColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Session-owned, view-specific LRMS marker cache. No retained marker objects. */
final class SurveyMarkerCache implements AutoCloseable {

    static final int BYTES_PER_MARKER = 3 * Integer.BYTES + Byte.BYTES;
    private static final Observation[] CATEGORIES = Observation.values();

    private final MemoryScope scope;
    private final IntColumn xs;
    private final IntColumn ys;
    private final IntColumn zs;
    private final ByteColumn categories;
    private Cuboid visible;
    private int cursor;
    private int size;

    private SurveyMarkerCache(MemoryScope scope, ArenaStorage arena, int capacity, Cuboid visible) {
        this.scope = scope;
        this.visible = visible;
        xs = arena.allocateIntColumn(capacity).ok().toOptional().orElseThrow();
        ys = arena.allocateIntColumn(capacity).ok().toOptional().orElseThrow();
        zs = arena.allocateIntColumn(capacity).ok().toOptional().orElseThrow();
        categories = arena.allocateByteColumn(capacity).ok().toOptional().orElseThrow();
    }

    /** At most one marker per admitted cell; exact aligned primitive storage. */
    static Result<SurveyMarkerCache, MemoryError> create(int total, Cuboid visible, MemoryBudget budget) {
        var scope = new MemoryScope(budget, MemoryBackend.HEAP);
        boolean retained = false;
        try {
            var result = scope.allocateArena(total * BYTES_PER_MARKER)
                    .map(arena -> new SurveyMarkerCache(scope, arena, total, visible));
            retained = result.isOk();
            return result;
        } finally {
            if (!retained) {
                scope.close();
            }
        }
    }

    ClientSurveySession.CacheProgress advance(ClientSurveyMap map, SurveyPageDelivery.Scope geometry,
            Cuboid nextView) {
        if (!visible.equals(nextView)) {
            visible = nextView;
            cursor = 0;
            size = 0;
        }
        int committed = map.committedCells();
        if (cursor < committed) {
            var batch = SurveyProjection.project(map, geometry, cursor, visible).ok().toOptional().orElseThrow();
            int nextSize = size;
            for (var marker : batch.markers()) {
                var point = marker.position();
                xs.set(nextSize, point.x());
                ys.set(nextSize, point.y());
                zs.set(nextSize, point.z());
                categories.set(nextSize, (byte) marker.observation().ordinal());
                nextSize++;
            }
            size = nextSize;
            cursor = batch.next();
        }
        return new ClientSurveySession.CacheProgress(cursor, committed, map.cellCount(), size);
    }

    Option<SurveyProjection.Marker> markerAt(int index) {
        if (index < 0 || index >= size) {
            return none();
        }
        return some(new SurveyProjection.Marker(new BlockPoint(xs.get(index), ys.get(index), zs.get(index)),
                CATEGORIES[categories.get(index)]));
    }

    @Override
    public void close() {
        scope.close();
    }
}
