package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.function.Function;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

import static java.util.Objects.requireNonNull;

/** One flat crop bed, founded by the owner; no inventory or world mutation. */
public final class StarterFarm {
    public static final int MIN_CELLS = 4;
    public static final int MAX_CELLS = 32;
    private StarterFarm() {}

    /** Crops sharing the ordinary farmland/crop-block lifecycle. */
    public enum Crop {
        WHEAT, CARROT, POTATO, BEETROOT, PUMPKIN, MELON, SUGAR_CANE;
        public String id() { return name().toLowerCase(java.util.Locale.ROOT); }
        public static java.util.Optional<Crop> fromId(String id) {
            for (var crop : values()) if (crop.id().equals(id)) return java.util.Optional.of(crop);
            return java.util.Optional.empty();
        }
    }

    public enum Cell { UNKNOWN, INVALID, EMPTY, CANE_EMPTY, FRUIT_SPACE, GROWING, MATURE, FRUIT }
    public enum Status { UNKNOWN, INVALID, NEED_SEEDING, READY }

    public record Survey(Status status, int cells, int planted, int mature) {
        public boolean founded() { return status == Status.READY; }
    }

    /** Selection covers crop cells, with farmland directly below inside the territory. */
    public static boolean eligible(Cuboid field, Cuboid territory) {
        if (field.min().y() != field.max().y() || field.min().y() <= territory.min().y()
                || !territory.contains(field.min()) || !territory.contains(field.max())
                || !field.fitsVolume(MAX_CELLS)) return false;
        long width = (long) field.max().x() - field.min().x() + 1;
        long depth = (long) field.max().z() - field.min().z() + 1;
        return width * depth >= MIN_CELLS;
    }

    public static Survey survey(Cuboid field, Cuboid territory, Function<BlockPoint, Cell> reader) {
        requireNonNull(reader);
        if (!eligible(field, territory)) return new Survey(Status.INVALID, 0, 0, 0);
        int cells = 0, planted = 0, mature = 0;
        for (long z = field.min().z(); z <= field.max().z(); z++) {
            for (long x = field.min().x(); x <= field.max().x(); x++) {
                var cell = requireNonNull(reader.apply(new BlockPoint((int) x, field.min().y(), (int) z)));
                if (cell == Cell.UNKNOWN) return new Survey(Status.UNKNOWN, 0, 0, 0);
                if (cell == Cell.INVALID) return new Survey(Status.INVALID, 0, 0, 0);
                cells++;
                if (cell == Cell.GROWING || cell == Cell.MATURE) planted++;
                if (cell == Cell.MATURE || cell == Cell.FRUIT) mature++;
            }
        }
        return new Survey(planted >= MIN_CELLS ? Status.READY : Status.NEED_SEEDING, cells, planted, mature);
    }

    public record Work(BlockPoint crop, BlockPoint stance) {}

    /** Only perimeter crops accessible from outside the field; never route across planted soil. */
    public static java.util.List<Work> harvestOffers(Cuboid field, Cuboid territory,
            Function<BlockPoint, Cell> reader) {
        return offers(field, territory, reader, cell -> cell == Cell.MATURE || cell == Cell.FRUIT, true);
    }

    /** A persisted field designation is the founding proof, not the current crop count.
     * Allows harvesting the final three plants without needing to replenish seeds first. */
    public static java.util.List<Work> registeredHarvestOffers(Cuboid field, Cuboid territory,
            Function<BlockPoint, Cell> reader) {
        return offers(field, territory, reader, cell -> cell == Cell.MATURE || cell == Cell.FRUIT, false);
    }

    /** Existing registered fields can be restored even when all crops have been harvested.
     * The caller must independently verify the persisted owner designation. */
    public static java.util.List<Work> plantingOffers(Cuboid field, Cuboid territory,
            Function<BlockPoint, Cell> reader) {
        return offers(field, territory, reader, cell -> cell == Cell.EMPTY, false);
    }

    public static java.util.List<Work> plantingOffers(Cuboid field, Cuboid territory,
            Function<BlockPoint, Cell> reader, Crop crop) {
        requireNonNull(crop);
        return offers(field, territory, reader,
                cell -> cell == (crop == Crop.SUGAR_CANE ? Cell.CANE_EMPTY : Cell.EMPTY), false);
    }

    /** Perennial crops leave the base planted, so collection cannot depend on empty cells. */
    public static java.util.List<Work> collectionOffers(Cuboid field, Cuboid territory,
            Function<BlockPoint, Cell> reader) {
        return offers(field, territory, reader, cell -> true, false);
    }

    private static java.util.List<Work> offers(Cuboid field, Cuboid territory,
            Function<BlockPoint, Cell> reader, java.util.function.Predicate<Cell> target, boolean requireSeeded) {
        var survey = survey(field, territory, reader);
        if (survey.status() == Status.UNKNOWN || survey.status() == Status.INVALID
                || (requireSeeded && !survey.founded())) return java.util.List.of();
        var result = new java.util.ArrayList<Work>();
        for (long z = field.min().z(); z <= field.max().z(); z++) {
            for (long x = field.min().x(); x <= field.max().x(); x++) {
                var crop = new BlockPoint((int) x, field.min().y(), (int) z);
                if (!target.test(reader.apply(crop))) continue;
                for (var delta : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    long sx = x + delta[0], sz = z + delta[1];
                    if (sx < territory.min().x() || sx > territory.max().x()
                            || sz < territory.min().z() || sz > territory.max().z()) continue;
                    var stance = new BlockPoint((int) sx, crop.y(), (int) sz);
                    if (!field.contains(stance)) result.add(new Work(crop, stance));
                }
            }
        }
        return java.util.List.copyOf(result);
    }
}
