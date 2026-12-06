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
        var origin = OverlayDistance.center(interest);
        var nearest = new ArrayList<RankedZone>(MAX_ZONES);
        for (var zone : access.intersecting(interest)) {
            if (visible.test(zone)) {
                insertNearest(nearest, zone, OverlayDistance.toBounds(origin, zone.definition().bounds()));
            }
        }
        for (var ranked : nearest) {
            var definition = ranked.zone().definition();
            result.add(new Outline(definition.bounds(), COLORS.getOrDefault(definition.type(), DEFAULT_COLOR)));
        }
        return new ZoneOverlay(result);
    }

    private record RankedZone(SpatialZone zone, long distance) {}

    /** Keep at most MAX_ZONES entries; equal distances retain registry UUID order. */
    private static void insertNearest(List<RankedZone> nearest, SpatialZone zone, long distance) {
        int position = 0;
        while (position < nearest.size() && nearest.get(position).distance() <= distance) {
            position++;
        }
        if (position == MAX_ZONES) {
            return;
        }
        if (nearest.size() == MAX_ZONES) {
            nearest.removeLast();
        }
        nearest.add(position, new RankedZone(zone, distance));
    }
}
