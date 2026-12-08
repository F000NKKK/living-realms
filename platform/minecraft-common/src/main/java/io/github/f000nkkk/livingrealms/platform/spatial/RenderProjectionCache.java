package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static java.util.Objects.requireNonNull;

/**
 * Client-thread projection cache. The factory creates immutable native values.
 * Reuses only source box identity, not equality, to respect world boundaries.
 * Holds one current frame; returned immutable lists remain valid after updates.
 */
public final class RenderProjectionCache<T> {

    private final Function<ZoneRenderGeometry.Box, T> factory;
    private ZoneRenderGeometry source;
    private List<T> values = List.of();

    public RenderProjectionCache(Function<ZoneRenderGeometry.Box, T> factory) {
        this.factory = requireNonNull(factory);
    }

    public List<T> prepare(ZoneRenderGeometry geometry) {
        requireNonNull(geometry);
        if (source == geometry) {
            return values;
        }
        var previous = source == null ? List.<ZoneRenderGeometry.Box>of() : source.boxes();
        var current = geometry.boxes();
        var prepared = new ArrayList<T>(current.size());
        for (int i = 0; i < current.size(); i++) {
            prepared.add(reuseOrCreate(current.get(i), i, previous));
        }
        // Publish only after all conversions succeed.
        values = List.copyOf(prepared);
        source = geometry;
        return values;
    }

    private T reuseOrCreate(ZoneRenderGeometry.Box box, int index, List<ZoneRenderGeometry.Box> previous) {
        // Most interactive edits retain both order and identity. Check the original slot
        // before scanning for reordered/duplicated boxes; do not allocate an identity map.
        if (index < previous.size() && previous.get(index) == box) {
            return values.get(index);
        }
        for (int i = 0; i < previous.size(); i++) {
            if (previous.get(i) == box) {
                return values.get(i);
            }
        }
        return factory.apply(box);
    }

    /** Drop a channel's old native references even when render submission is suspended. */
    public boolean discardIfEmpty(ZoneRenderGeometry geometry) {
        if (!geometry.boxes().isEmpty()) {
            return false;
        }
        clear();
        return true;
    }

    public void clear() {
        source = null;
        values = List.of();
    }
}
