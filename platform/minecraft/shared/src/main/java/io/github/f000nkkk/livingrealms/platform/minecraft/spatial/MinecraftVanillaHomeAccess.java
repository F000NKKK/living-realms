package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** External walking corridor only. It cannot certify access to the individual build cells. */
final class MinecraftVanillaHomeAccess {
    record RoundTrip(int approachSteps, int retreatSteps) {}

    private MinecraftVanillaHomeAccess() {}

    static Result<RoundTrip, CitizenPathSearch.Failure> inspect(Cuboid territory, Cuboid footprint,
            BlockPoint start, BlockPoint landing, MemoryBudget budget, CitizenPathSearch.Reader reader) {
        if (insideFootprint(start, footprint) || insideFootprint(landing, footprint)) {
            return err(CitizenPathSearch.Failure.NO_PATH);
        }
        CitizenPathSearch.Reader outside = (from, to) ->
                insideFootprint(from, footprint) || insideFootprint(to, footprint)
                        ? CitizenPathSearch.Edge.BLOCKED : reader.read(from, to);
        if (start.equals(landing)) {
            if (!territory.contains(start) || start.y() <= territory.min().y() || start.y() >= territory.max().y()) {
                return err(CitizenPathSearch.Failure.OUTSIDE_WINDOW);
            }
            return switch (outside.read(start, start)) {
                case PASSABLE -> ok(new RoundTrip(0, 0));
                case BLOCKED -> err(CitizenPathSearch.Failure.NO_PATH);
                case UNAVAILABLE -> err(CitizenPathSearch.Failure.INCOMPLETE);
            };
        }
        // Keep the conservative level-walk corridor. A vertical edge or a scaffold is not assumed.
        CitizenPathSearch.Reader noShaft = (from, to) -> CitizenPathSearch.Edge.BLOCKED;
        return CitizenPathSearch.findConstruction(territory, start, landing, budget, outside, noShaft)
                .andThen(approach -> CitizenPathSearch.findConstruction(territory, landing, start, budget, outside, noShaft)
                        .andThen(retreat -> ok(new RoundTrip(approach.distance(), retreat.distance()))));
    }

    static Cuboid searchArea(Cuboid territory, BlockPoint start, BlockPoint landing) {
        long radius = CitizenPathSearch.CONSTRUCTION_RADIUS;
        return new Cuboid(
                new BlockPoint((int) Math.max(territory.min().x(), Math.min((long) start.x(), landing.x()) - radius),
                        Math.min(start.y(), landing.y()),
                        (int) Math.max(territory.min().z(), Math.min((long) start.z(), landing.z()) - radius)),
                new BlockPoint((int) Math.min(territory.max().x(), Math.max((long) start.x(), landing.x()) + radius),
                        (int) Math.min(territory.max().y(), Math.max((long) start.y(), landing.y()) + 1),
                        (int) Math.min(territory.max().z(), Math.max((long) start.z(), landing.z()) + radius)));
    }

    private static boolean insideFootprint(BlockPoint point, Cuboid footprint) {
        return point.x() >= footprint.min().x() && point.x() <= footprint.max().x()
                && point.z() >= footprint.min().z() && point.z() <= footprint.max().z();
    }
}
