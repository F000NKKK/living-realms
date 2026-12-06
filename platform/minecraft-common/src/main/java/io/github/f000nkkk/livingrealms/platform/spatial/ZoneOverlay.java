package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

/** Bounded, immutable, permission-filtered render projection; never contains owner IDs. */
public record ZoneOverlay(List<Outline> outlines) {

    public static final int MAX_ZONES = 4;
    public static final int SELECTION_COLOR = 0xffd34d;
    private static final int DEFAULT_COLOR = 0xb69bff;
    private static final Map<NamespacedId, Integer> COLORS = Map.of(
            new NamespacedId("livingrealms", "roadway"), 0x55caff,
            new NamespacedId("livingrealms", "curb"), 0xff963c,
            new NamespacedId("livingrealms", "sidewalk"), 0x64e4a0,
            new NamespacedId("livingrealms", "residential"), 0xe88ec6);

    public record Outline(Cuboid bounds, int rgb) {}

    public ZoneOverlay {
        outlines = List.copyOf(outlines);
    }

    /** The access scope must be constructed for this request on the server owner. */
    public static ZoneOverlay capture(PlayerZoneAccess access, Option<Cuboid> selection, Cuboid interest) {
        return capture(access, selection, interest, zone -> true);
    }

    /** Apply the visibility predicate after authorization and before the visible-zone budget. */
    public static ZoneOverlay capture(PlayerZoneAccess access, Option<Cuboid> selection, Cuboid interest,
            Predicate<SpatialZone> visible) {
        var result = new ArrayList<Outline>(MAX_ZONES + 1);
        if (selection instanceof Some<Cuboid>(var bounds) && bounds.intersects(interest)) {
            result.add(new Outline(bounds, SELECTION_COLOR));
        }
        access.intersecting(interest).stream().filter(visible).limit(MAX_ZONES)
                .forEach(zone -> result.add(new Outline(zone.definition().bounds(),
                        COLORS.getOrDefault(zone.definition().type(), DEFAULT_COLOR))));
        return new ZoneOverlay(result);
    }
}
