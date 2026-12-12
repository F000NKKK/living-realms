package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

final class DemographicSupplySurveyTest {
    private static final Cuboid TERRITORY = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(31, 31, 31));

    @Test
    void scansEveryInclusiveCellExactlyOnce() {
        var region = new Cuboid(new BlockPoint(1, 2, 3), new BlockPoint(4, 5, 6));
        var visited = new HashSet<BlockPoint>();
        var report = DemographicSupplySurvey.observe(region, TERRITORY, point -> {
            assertTrue(visited.add(point));
            return new DemographicSupplySurvey.Cell(true, 2, 1);
        });
        assertEquals(64, visited.size());
        assertEquals(new CitizenWorldContracts.ResourceObservation(true, 128, 64), report);
    }

    @Test
    void rejectsOutsideAndExcessiveRegionsWithoutReads() {
        var outside = new Cuboid(new BlockPoint(-1, 0, 0), new BlockPoint(0, 0, 0));
        assertEquals(DemographicSupplySurvey.UNKNOWN, DemographicSupplySurvey.observe(outside, TERRITORY,
                point -> { throw new AssertionError("Unexpected read"); }));
        var outsideMax = new Cuboid(new BlockPoint(31, 31, 31), new BlockPoint(32, 31, 31));
        assertEquals(DemographicSupplySurvey.UNKNOWN, DemographicSupplySurvey.observe(outsideMax, TERRITORY,
                point -> { throw new AssertionError("Unexpected read"); }));
        assertEquals(DemographicSupplySurvey.UNKNOWN, DemographicSupplySurvey.observe(TERRITORY, TERRITORY,
                point -> { throw new AssertionError("Unexpected read"); }));
    }

    @Test
    void rejectsIncompleteOrOverflowingObservation() {
        var region = new Cuboid(new BlockPoint(1, 2, 3), new BlockPoint(2, 2, 3));
        assertEquals(DemographicSupplySurvey.UNKNOWN, DemographicSupplySurvey.observe(region, TERRITORY,
                point -> point.x() == 1 ? new DemographicSupplySurvey.Cell(true, 100, 8)
                        : DemographicSupplySurvey.Cell.UNAVAILABLE));
        assertEquals(DemographicSupplySurvey.UNKNOWN, DemographicSupplySurvey.observe(region, TERRITORY,
                point -> new DemographicSupplySurvey.Cell(true, Long.MAX_VALUE, 0)));
        assertEquals(DemographicSupplySurvey.UNKNOWN, DemographicSupplySurvey.observe(region, TERRITORY,
                point -> new DemographicSupplySurvey.Cell(true, 0, Integer.MAX_VALUE)));
        assertThrows(IllegalArgumentException.class, () -> new DemographicSupplySurvey.Cell(true, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new DemographicSupplySurvey.Cell(true, 0, -1));
    }

    @Test
    void integerCoordinateBoundaryDoesNotWrap() {
        var point = new BlockPoint(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
        var region = new Cuboid(point, point);
        assertEquals(new CitizenWorldContracts.ResourceObservation(true, 0, 0),
                DemographicSupplySurvey.observe(region, region, p -> {
                    assertEquals(point, p);
                    return DemographicSupplySurvey.Cell.EMPTY;
                }));
    }
}
