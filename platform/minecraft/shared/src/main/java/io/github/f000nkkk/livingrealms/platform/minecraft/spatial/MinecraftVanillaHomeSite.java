package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterSiteSearch;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterSiteSearch.Failure;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterSiteSearch.Observation;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterSiteSearch.Reader;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Read-only fit for the unrotated plains house; a local landing is not a builder route. */
final class MinecraftVanillaHomeSite {
    static final int MAX_FILL_DEPTH = 8;

    /** Each column is grounded; cells are ordered bottom first. This is not a build order. */
    record Site(BlockPoint origin, List<BlockPoint> foundation, int maxDepth) {
        Site {
            foundation = List.copyOf(foundation);
        }
    }

    private MinecraftVanillaHomeSite() {}

    static Result<Site, Failure> find(MinecraftVanillaHome.Plan plan, Cuboid selection,
            Cuboid territory, Reader reader) {
        var shape = plan.quote();
        var min = selection.min();
        var max = selection.max();
        if ((long) max.x() - min.x() + 1 != shape.width() || (long) max.z() - min.z() + 1 != shape.depth()
                || (long) max.y() - min.y() > ShelterSiteSearch.MAX_SELECTION_RELIEF) {
            return err(Failure.INVALID_CANDIDATES);
        }
        boolean incomplete = false;
        Site leastFill = null;
        // Upper selected level, one above (selection on the grass), then the remaining levels.
        long relief = (long) max.y() - min.y();
        for (int candidate = 0; candidate < relief + 2; candidate++) {
            long y = (long) max.y() + (candidate <= 1 ? candidate : 1 - candidate);
            if (y - 1 < territory.min().y() || y + shape.height() - 1 > territory.max().y()
                    || (long) min.x() - 1 < territory.min().x() || max.x() > territory.max().x()
                    || min.z() < territory.min().z() || max.z() > territory.max().z()) continue;
            var origin = new BlockPoint(min.x(), (int) y, min.z());
            var candidateSite = inspect(plan, origin, territory.min().y(), reader);
            if (candidateSite.isOk()) {
                var ready = candidateSite.ok().toOptional().orElseThrow();
                if (ready.foundation().isEmpty()) return ok(ready);
                if (leastFill == null || leastFill.foundation().size() > ready.foundation().size()) {
                    leastFill = ready;
                }
            } else if (candidateSite.isErrAnd(Failure.INCOMPLETE::equals)) {
                incomplete = true;
            }
        }
        if (leastFill != null) return ok(leastFill);
        return err(incomplete ? Failure.INCOMPLETE : Failure.NO_SITE);
    }

    private static Result<Site, Failure> inspect(MinecraftVanillaHome.Plan plan, BlockPoint origin,
            int minY, Reader reader) {
        var foundation = new ArrayList<BlockPoint>();
        int maxDepth = 0;
        for (var support : plan.groundSupports()) {
            int depth = 0;
            while (true) {
                int offset = support.getY() - depth;
                if ((long) origin.y() + offset < minY) return err(Failure.NO_SITE);
                var state = reader.read(at(origin, support.getX(), offset, support.getZ()));
                if (state == Observation.SUPPORT) break;
                if (state != Observation.CLEAR) return refuse(state);
                if (depth == MAX_FILL_DEPTH) return err(Failure.NO_SITE);
                depth++;
            }
            maxDepth = Math.max(maxDepth, depth);
            for (int offset = support.getY() - depth + 1; offset <= support.getY(); offset++) {
                foundation.add(at(origin, support.getX(), offset, support.getZ()));
            }
        }
        // Keep both the occupied cells and the interior air empty before approving the site.
        var shape = plan.quote();
        for (int y = 0; y < shape.height(); y++) {
            for (int z = 0; z < shape.depth(); z++) {
                for (int x = 0; x < shape.width(); x++) {
                    var state = reader.read(at(origin, x, y, z));
                    if (state != Observation.CLEAR) return refuse(state);
                }
            }
        }
        int z = MinecraftVanillaHome.entrance().getZ();
        // Vanilla has a west-facing approach to the entrance stair.
        for (int height = 0; height <= 1; height++) {
            var state = reader.read(at(origin, -1, height, z));
            if (state != Observation.CLEAR) return refuse(state);
        }
        var landing = reader.read(at(origin, -1, -1, z));
        if (landing != Observation.SUPPORT) {
            if (landing != Observation.CLEAR) return refuse(landing);
            if ((long) origin.y() - 2 < minY) return err(Failure.NO_SITE);
            var lower = reader.read(at(origin, -1, -2, z));
            if (lower != Observation.SUPPORT) return refuse(lower);
        }
        return ok(new Site(origin, foundation, maxDepth));
    }

    private static Result<Site, Failure> refuse(Observation actual) {
        return err(actual == Observation.UNAVAILABLE ? Failure.INCOMPLETE : Failure.NO_SITE);
    }

    private static BlockPoint at(BlockPoint origin, int x, int y, int z) {
        return new BlockPoint(origin.x() + x, origin.y() + y, origin.z() + z);
    }
}
