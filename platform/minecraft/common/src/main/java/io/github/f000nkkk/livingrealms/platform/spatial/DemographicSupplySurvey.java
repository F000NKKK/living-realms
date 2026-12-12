package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

import static java.util.Objects.requireNonNull;

/** Read-only, bounded observation of an explicitly designated supply region. */
public final class DemographicSupplySurvey {
    public static final int MAX_CELLS = 128;
    public static final CitizenWorldContracts.ResourceObservation UNKNOWN =
            new CitizenWorldContracts.ResourceObservation(false, 0, 0);

    public record Cell(boolean verified, long foodUnits, int beds) {
        public static final Cell EMPTY = new Cell(true, 0, 0);
        public static final Cell UNAVAILABLE = new Cell(false, 0, 0);

        public Cell {
            if (foodUnits < 0 || beds < 0) throw new IllegalArgumentException("Negative cell supply");
        }
    }

    @FunctionalInterface
    public interface Reader {
        Cell read(BlockPoint point);
    }

    private DemographicSupplySurvey() {}

    public static boolean eligible(Cuboid region, Cuboid territory) {
        requireNonNull(region);
        requireNonNull(territory);
        return territory.contains(region.min()) && territory.contains(region.max())
                && region.fitsVolume(MAX_CELLS);
    }

    /** No partial scan authorizes a birth, and no arithmetic overflow authorizes one. */
    public static CitizenWorldContracts.ResourceObservation observe(Cuboid region, Cuboid territory, Reader reader) {
        requireNonNull(reader);
        if (!eligible(region, territory)) return UNKNOWN;
        long food = 0;
        int beds = 0;
        for (long y = region.min().y(); y <= region.max().y(); y++) {
            for (long z = region.min().z(); z <= region.max().z(); z++) {
                for (long x = region.min().x(); x <= region.max().x(); x++) {
                    var cell = requireNonNull(reader.read(new BlockPoint((int) x, (int) y, (int) z)));
                    if (!cell.verified() || Long.MAX_VALUE - food < cell.foodUnits()
                            || Integer.MAX_VALUE - beds < cell.beds()) return UNKNOWN;
                    food += cell.foodUnits();
                    beds += cell.beds();
                }
            }
        }
        return new CitizenWorldContracts.ResourceObservation(true, food, beds);
    }
}
