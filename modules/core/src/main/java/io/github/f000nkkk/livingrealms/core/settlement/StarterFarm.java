package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.function.Function;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

import static java.util.Objects.requireNonNull;

/** One flat wheat bed, founded by the owner; no inventory or world mutation. */
public final class StarterFarm {
    public static final int MIN_CELLS = 4;
    public static final int MAX_CELLS = 32;
    private StarterFarm() {}

    public enum Cell { UNKNOWN, INVALID, EMPTY, GROWING, MATURE }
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
                if (cell == Cell.MATURE) mature++;
            }
        }
        return new Survey(planted >= MIN_CELLS ? Status.READY : Status.NEED_SEEDING, cells, planted, mature);
    }
}
