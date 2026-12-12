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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Read-only fit for the unrotated plains house; a local landing is not a builder route. */
final class MinecraftVanillaHomeSite {
    static final int MAX_FILL_DEPTH = 8;

    static final int MAX_CUT_HEIGHT = 2;

    /** Grounded fill is bottom first; shallow cuts are top first. Neither list authorizes a write. */
    record Site(BlockPoint origin, BlockPoint landing, List<BlockPoint> foundation, List<BlockPoint> excavation, int maxDepth) {
        Site {
            foundation = List.copyOf(foundation);
            excavation = List.copyOf(excavation);
        }

        int terrainEdits() {
            return foundation.size() + excavation.size();
        }
    }

    /** Preview only: these two block types can still have been deliberately placed by a player. */
    static boolean excavatable(BlockState state) {
        return state.getFluidState().isEmpty() && (state.is(Blocks.DIRT) || state.is(Blocks.GRASS_BLOCK));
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
        Site leastWork = null;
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
                if (ready.terrainEdits() == 0) return ok(ready);
                if (leastWork == null || leastWork.terrainEdits() > ready.terrainEdits()) {
                    leastWork = ready;
                }
            } else if (candidateSite.isErrAnd(Failure.INCOMPLETE::equals)) {
                incomplete = true;
            }
        }
        if (leastWork != null) return ok(leastWork);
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
                if (ground(state)) break;
                if (state != Observation.CLEAR) return refuse(state);
                if (depth == MAX_FILL_DEPTH) return err(Failure.NO_SITE);
                depth++;
            }
            maxDepth = Math.max(maxDepth, depth);
            for (int offset = support.getY() - depth + 1; offset <= support.getY(); offset++) {
                foundation.add(at(origin, support.getX(), offset, support.getZ()));
            }
        }
        // Read from the top down so shallow cuts are ordered without mining under an overhang.
        var excavation = new ArrayList<BlockPoint>();
        var shape = plan.quote();
        for (int y = shape.height() - 1; y >= 0; y--) {
            for (int z = 0; z < shape.depth(); z++) {
                for (int x = 0; x < shape.width(); x++) {
                    var cell = at(origin, x, y, z);
                    var state = reader.read(cell);
                    if (state == Observation.CLEARABLE && y < MAX_CUT_HEIGHT) {
                        excavation.add(cell);
                    } else if (state != Observation.CLEAR) {
                        return refuse(state);
                    }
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
        if (!ground(landing)) {
            if (landing != Observation.CLEAR) return refuse(landing);
            if ((long) origin.y() - 2 < minY) return err(Failure.NO_SITE);
            var lower = reader.read(at(origin, -1, -2, z));
            if (!ground(lower)) return refuse(lower);
        }
        int feet = ground(landing) ? 0 : -1;
        return ok(new Site(origin, at(origin, -1, feet, z), foundation, excavation, maxDepth));
    }

    private static boolean ground(Observation actual) {
        return actual == Observation.SUPPORT || actual == Observation.CLEARABLE;
    }

    private static Result<Site, Failure> refuse(Observation actual) {
        return err(actual == Observation.UNAVAILABLE ? Failure.INCOMPLETE : Failure.NO_SITE);
    }

    private static BlockPoint at(BlockPoint origin, int x, int y, int z) {
        return new BlockPoint(origin.x() + x, origin.y() + y, origin.z() + z);
    }
}
