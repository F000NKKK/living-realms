package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialDemand;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** A cold, position-bound work proposal. Routes, physical ground and write authority are not implied. */
record MinecraftVanillaHomeWorkPlan(List<BlockPoint> excavation, List<MinecraftVanillaHomeSlices.Slice> slices,
        List<PlacementMaterialDemand.ItemCount> demand) {
    enum Failure { OUTSIDE, INVALID_PLAN }

    record Cell(BlockPoint point, BlockState state) {}

    /** One stock item covers the whole group, including doors and beds. */
    record Placement(Item item, List<Cell> cells, List<BlockPoint> supports) {
        Placement {
            cells = List.copyOf(cells);
            supports = List.copyOf(supports);
        }
    }

    MinecraftVanillaHomeWorkPlan {
        excavation = List.copyOf(excavation);
        slices = List.copyOf(slices);
        demand = List.copyOf(demand);
    }

    List<Placement> placements() {
        return slices.stream().flatMap(slice -> slice.placements().stream()).toList();
    }

    static Result<MinecraftVanillaHomeWorkPlan, Failure> at(MinecraftVanillaHome.Plan house,
            MinecraftVanillaHomeSite.Site site, Cuboid territory) {
        var origin = site.origin();
        var quote = house.quote();
        var max = translated(origin, new BlockPos(quote.width() - 1, quote.height() - 1, quote.depth() - 1), territory);
        if (!territory.contains(origin) || !territory.contains(site.landing()) || max == null) return err(Failure.OUTSIDE);
        var footprint = new Cuboid(origin, max);
        var cuts = new HashSet<BlockPoint>();
        for (var point : site.excavation()) {
            if (!footprint.contains(point) || !cuts.add(point)
                    || (long) point.y() - origin.y() >= MinecraftVanillaHomeSite.MAX_CUT_HEIGHT) {
                return err(Failure.INVALID_PLAN);
            }
            if (point.y() > origin.y() && cuts.contains(new BlockPoint(point.x(), point.y() - 1, point.z()))) {
                return err(Failure.INVALID_PLAN);
            }
        }

        var ground = new HashSet<BlockPoint>();
        for (var relative : house.groundSupports()) {
            var point = translated(origin, relative, territory);
            if (point == null) return err(Failure.OUTSIDE);
            ground.add(point);
        }
        var placements = new ArrayList<Placement>(site.foundation().size() + house.placements().size());
        var fill = appendFoundation(site, territory, ground, placements);
        if (fill.isErr()) return err(fill.err().toOptional().orElseThrow());

        var front = new HashSet<>(ground);
        int blocks = 0;
        for (var step : house.placements()) {
            var supports = new ArrayList<BlockPoint>(step.supports().size());
            for (var relative : step.supports()) {
                var point = translated(origin, relative, territory);
                if (point == null) return err(Failure.OUTSIDE);
                if (!front.contains(point)) return err(Failure.INVALID_PLAN);
                supports.add(point);
            }
            var cells = new ArrayList<Cell>(step.cells().size());
            if (step.cells().isEmpty() || step.cells().size() > 2) return err(Failure.INVALID_PLAN);
            for (var cell : step.cells()) {
                var point = translated(origin, cell.point(), territory);
                if (point == null) return err(Failure.OUTSIDE);
                if (!footprint.contains(point) || !front.add(point)) return err(Failure.INVALID_PLAN);
                cells.add(new Cell(point, cell.state()));
                blocks++;
            }
            placements.add(new Placement(step.item(), cells, supports));
        }
        if (blocks != quote.blocks()) return err(Failure.INVALID_PLAN);
        var surveyedGround = new HashSet<>(ground);
        // The bottom of each verified fill column rests on native terrain.
        var fillCells = Set.copyOf(site.foundation());
        for (var step : placements.subList(0, fill.ok().toOptional().orElseThrow())) {
            var support = step.supports().getFirst();
            if (!fillCells.contains(support)) surveyedGround.add(support);
        }
        return MinecraftVanillaHomeSlices.order(placements, surveyedGround, origin.y())
                .map(slices -> new MinecraftVanillaHomeWorkPlan(site.excavation(), slices, price(placements)))
                .mapErr(failure -> Failure.INVALID_PLAN);
    }

    private static Result<Integer, Failure> appendFoundation(MinecraftVanillaHomeSite.Site site, Cuboid territory,
            HashSet<BlockPoint> ground, ArrayList<Placement> placements) {
        var seen = new HashSet<BlockPoint>();
        var needed = new HashSet<>(site.foundation());
        if (needed.size() != site.foundation().size()) return err(Failure.INVALID_PLAN);
        for (var point : site.foundation()) {
            long depth = (long) site.origin().y() - point.y();
            if (depth < 1 || depth > MinecraftVanillaHomeSite.MAX_FILL_DEPTH
                    || !ground.contains(new BlockPoint(point.x(), site.origin().y() - 1, point.z()))) {
                return err(Failure.INVALID_PLAN);
            }
            var support = translated(point, new BlockPos(0, -1, 0), territory);
            if (support == null || !territory.contains(point)) return err(Failure.OUTSIDE);
            if (needed.contains(support) && !seen.contains(support)) return err(Failure.INVALID_PLAN);
            if (depth > 1 && !needed.contains(new BlockPoint(point.x(), point.y() + 1, point.z()))) {
                return err(Failure.INVALID_PLAN);
            }
            placements.add(new Placement(Items.COBBLESTONE,
                    List.of(new Cell(point, Blocks.COBBLESTONE.defaultBlockState())), List.of(support)));
            seen.add(point);
        }
        return ok(placements.size());
    }

    private static List<PlacementMaterialDemand.ItemCount> price(List<Placement> placements) {
        var counts = new TreeMap<NamespacedId, Integer>();
        for (var placement : placements) {
            var id = BuiltInRegistries.ITEM.getKey(placement.item());
            counts.merge(new NamespacedId(id.getNamespace(), id.getPath()), 1, Integer::sum);
        }
        return counts.entrySet().stream()
                .map(entry -> new PlacementMaterialDemand.ItemCount(entry.getKey(), entry.getValue())).toList();
    }

    private static BlockPoint translated(BlockPoint origin, BlockPos offset, Cuboid territory) {
        long x = (long) origin.x() + offset.getX();
        long y = (long) origin.y() + offset.getY();
        long z = (long) origin.z() + offset.getZ();
        return x < territory.min().x() || x > territory.max().x()
                || y < territory.min().y() || y > territory.max().y()
                || z < territory.min().z() || z > territory.max().z() ? null : new BlockPoint((int) x, (int) y, (int) z);
    }
}
