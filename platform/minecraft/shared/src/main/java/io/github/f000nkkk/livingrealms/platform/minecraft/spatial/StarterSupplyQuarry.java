package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.Objects;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

/** Bounded, explicitly approved extraction footprint for the existing near-depot work path. */
final class StarterSupplyQuarry {
    private static final int MAX_CELLS = 128;
    private static final int PER_PASS = 8;
    private final Cuboid area;
    private final int width;
    private final int depth;
    private final int count;
    private int cursor;

    StarterSupplyQuarry(Cuboid area) {
        this.area = Objects.requireNonNull(area);
        if (!area.fitsVolume(MAX_CELLS)) throw new IllegalArgumentException("Invalid quarry volume");
        width = area.max().x() - area.min().x() + 1;
        depth = area.max().z() - area.min().z() + 1;
        count = (int) area.volume();
    }

    Cuboid area() { return area; }

    static boolean validSource(Cuboid area, BlockPoint stock) {
        return area.fitsVolume(MAX_CELLS) && MinecraftStarterWorkshop.sameChunk(area.min(), stock)
                && MinecraftStarterWorkshop.sameChunk(area.max(), stock) && !touchesColumn(area, stock);
    }

    static boolean allows(Cuboid area, Cuboid territory, Cuboid house, BlockPoint stock, BlockPoint marker,
            BlockPoint refuge) {
        return validSource(area, stock) && territory.contains(area.min()) && territory.contains(area.max())
                && (area.max().x() < house.min().x() || area.min().x() > house.max().x()
                        || area.max().z() < house.min().z() || area.min().z() > house.max().z())
                && !touchesColumn(area, marker) && !touchesColumn(area, refuge);
    }

    static boolean touchesColumn(Cuboid area, BlockPoint point) {
        return point.x() >= area.min().x() && point.x() <= area.max().x()
                && point.z() >= area.min().z() && point.z() <= area.max().z();
    }

    /** Highest layer first. A blocked candidate does not hold up the rest of the approved area. */
    BlockPoint next(Predicate<BlockPoint> usable) {
        for (int checked = 0; checked < Math.min(count, PER_PASS); checked++) {
            int index = cursor;
            cursor = (cursor + 1) % count;
            int layerSize = width * depth;
            var point = new BlockPoint(area.min().x() + index % width, area.max().y() - index / layerSize,
                    area.min().z() + (index % layerSize) / width);
            if (usable.test(point)) return point;
        }
        return null;
    }
}
