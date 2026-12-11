package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan;
import io.github.f000nkkk.livingrealms.core.knowledge.VanillaRailRouteSearch;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;

/** Bounded, immutable, permission-filtered render projection; never contains owner IDs. */
public record ZoneOverlay(List<Outline> outlines) {

    public static final int MAX_ZONES = 4;
    public static final int MAX_FRAME_OUTLINES = VanillaRailRouteSearch.MAX_ROUTE_CELLS;
    public static final int RAIL_COLOR = 0xffb52e;
    public static final int SELECTION_COLOR = 0xffd34d;
    public static final int TARGET_COLOR = 0xffffff;
    public static final int PROJECT_COLOR = 0x37e0d1;
    public static final int PLACEMENT_COLOR = 0x70ff36;
    public static final int CONFLICT_COLOR = 0xff4040;
    private static final long TARGET_PRIORITY = -1L;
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

    /** Exclusive read-only preview; caller reauthorizes the already surveyed route before projection. */
    public static ZoneOverlay railRoute(List<BlockPoint> cells, Cuboid interest) {
        requireNonNull(cells);
        requireNonNull(interest);
        if (cells.size() < 2 || cells.size() > MAX_FRAME_OUTLINES) {
            throw new IllegalArgumentException("Invalid trusted rail preview length");
        }
        var result = new ArrayList<Outline>(cells.size());
        for (var point : cells) {
            if (interest.contains(requireNonNull(point))) {
                result.add(new Outline(new Cuboid(point, point), RAIL_COLOR));
            }
        }
        return new ZoneOverlay(result);
    }

    /** The access scope must be constructed for this request on the server owner. */
    public static ZoneOverlay capture(PlayerZoneAccess access, Option<Cuboid> selection, Cuboid interest) {
        return capture(access, selection, interest, zone -> true);
    }

    /** Apply the visibility predicate after authorization and before the visible-zone budget. */
    public static ZoneOverlay capture(PlayerZoneAccess access, Option<Cuboid> selection, Cuboid interest,
            Predicate<SpatialZone> visible) {
        return capture(access, selection, interest, visible, none());
    }

    /** A current, authorized target gets priority within the same committed-zone budget. */
    public static ZoneOverlay capture(PlayerZoneAccess access, Option<Cuboid> selection, Cuboid interest,
            Predicate<SpatialZone> visible, Option<RealmZoneTargets.Target> target) {
        return capture(access, selection, interest, visible, target, none());
    }

    /**
     * A server-authorized project bounds preview takes one committed-zone slot.
     * The caller must revalidate source/destination ownership, dimension and revision.
     * This overload only projects geometry; the bounds do not authorize any action.
     */
    public static ZoneOverlay capture(PlayerZoneAccess access, Option<Cuboid> selection, Cuboid interest,
            Predicate<SpatialZone> visible, Option<RealmZoneTargets.Target> target, Option<Cuboid> project) {
        return capture(access, selection, interest, visible, target, project, StraightSamplePlan.Markers.EMPTY);
    }

    /** Bounded historical examples share the existing project and committed zone budget. */
    public static ZoneOverlay capture(PlayerZoneAccess access, Option<Cuboid> selection, Cuboid interest,
            Predicate<SpatialZone> visible, Option<RealmZoneTargets.Target> target, Option<Cuboid> project,
            StraightSamplePlan.Markers markers) {
        requireNonNull(target);
        requireNonNull(project);
        requireNonNull(markers);
        var result = new ArrayList<Outline>(MAX_ZONES + 1);
        if (selection instanceof Some<Cuboid>(var bounds) && bounds.intersects(interest)) {
            result.add(new Outline(bounds, SELECTION_COLOR));
        }
        int zoneLimit = MAX_ZONES;
        if (project instanceof Some<Cuboid>(var bounds) && bounds.intersects(interest)) {
            int before = result.size();
            result.add(new Outline(bounds, PROJECT_COLOR));
            addMarker(result, markers.placement(), bounds, interest, PLACEMENT_COLOR);
            addMarker(result, markers.conflict(), bounds, interest, CONFLICT_COLOR);
            zoneLimit -= result.size() - before;
        }
        var origin = OverlayDistance.center(interest);
        var nearest = new Nearest();
        access.visitIntersecting(interest, zone -> {
            if (visible.test(zone)) {
                boolean selected = target instanceof Some<RealmZoneTargets.Target>(var value)
                        && value.id().equals(zone.id())
                        && value.dimension().equals(zone.definition().dimension())
                        && value.revision().equals(zone.revision());
                long distance = selected ? TARGET_PRIORITY : OverlayDistance.toBounds(origin, zone.definition().bounds());
                nearest.insert(zone, distance);
            }
        });
        for (int i = 0; i < Math.min(nearest.size, zoneLimit); i++) {
            var definition = nearest.zones[i].definition();
            int color = nearest.distances[i] == TARGET_PRIORITY ? TARGET_COLOR
                    : COLORS.getOrDefault(definition.type(), DEFAULT_COLOR);
            result.add(new Outline(definition.bounds(), color));
        }
        return new ZoneOverlay(result);
    }

    private static void addMarker(List<Outline> outlines, Option<BlockPoint> marker,
            Cuboid project, Cuboid interest, int color) {
        marker.filter(project::contains).filter(interest::contains)
                .inspect(point -> outlines.add(new Outline(new Cuboid(point, point), color)));
    }

    /** Fixed top-K buffer: no allocation per accepted/replaced candidate. */
    private static final class Nearest {
        private final SpatialZone[] zones = new SpatialZone[MAX_ZONES];
        private final long[] distances = new long[MAX_ZONES];
        private int size;

        private void insert(SpatialZone zone, long distance) {
            int position = 0;
            while (position < size && compare(position, zone, distance) < 0) {
                position++;
            }
            if (position == MAX_ZONES) {
                return;
            }
            int newSize = Math.min(size + 1, MAX_ZONES);
            int shift = newSize - position - 1;
            System.arraycopy(zones, position, zones, position + 1, shift);
            System.arraycopy(distances, position, distances, position + 1, shift);
            zones[position] = zone;
            distances[position] = distance;
            size = newSize;
        }

        private int compare(int index, SpatialZone zone, long distance) {
            int order = Long.compare(distances[index], distance);
            return order != 0 ? order : zones[index].id().compareTo(zone.id());
        }
    }
}
