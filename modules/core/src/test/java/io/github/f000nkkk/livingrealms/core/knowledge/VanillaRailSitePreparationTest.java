package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterSiteSearch.Observation.*;
import static io.github.f000nkkk.livingrealms.core.knowledge.VanillaRailSitePreparation.Failure.INCOMPLETE;
import static io.github.f000nkkk.livingrealms.core.knowledge.VanillaRailSitePreparation.Failure.INVALID_GEOMETRY;
import static io.github.f000nkkk.livingrealms.core.knowledge.VanillaRailSitePreparation.Failure.OUTSIDE_CORRIDOR;
import static io.github.f000nkkk.livingrealms.core.knowledge.VanillaRailSitePreparation.Failure.OVERLAPPING_CORRIDOR;
import static io.github.f000nkkk.livingrealms.core.knowledge.VanillaRailSitePreparation.Failure.SUPPORT_MISSING;
import static org.junit.jupiter.api.Assertions.*;

final class VanillaRailSitePreparationTest {

    private static final BlockPoint START = new BlockPoint(0, 64, 0);
    private static final BlockPoint NEXT = new BlockPoint(1, 64, 0);
    private static final List<BlockPoint> FLAT = List.of(START, NEXT);
    private static final Cuboid PLOT = Cuboid.between(new BlockPoint(-5, 60, -5), new BlockPoint(70, 72, 5));
    private static final Cuboid EXCLUDED = Cuboid.between(new BlockPoint(-5, 60, -5), new BlockPoint(-1, 72, -1));

    private static BlockPoint at(BlockPoint point, int dy) {
        return new BlockPoint(point.x(), point.y() + dy, point.z());
    }

    @Test
    void acceptsSlopesAndReturnsExactImmutableClearanceWork() {
        var upper = new BlockPoint(2, 65, 0);
        var end = new BlockPoint(3, 65, 0);
        var route = new ArrayList<>(List.of(START, NEXT, upper, end));
        var supports = new HashSet<>(route.stream().map(point -> at(point, -1)).toList());
        var clear = List.of(START, at(NEXT, 2), at(upper, 1));
        var read = new HashSet<BlockPoint>();
        var plan = VanillaRailSitePreparation.prepare(route, PLOT, EXCLUDED, cell -> {
            assertTrue(read.add(cell));
            return supports.contains(cell) ? SUPPORT : clear.contains(cell) ? CLEARABLE : CLEAR;
        }).ok().toOptional().orElseThrow();
        assertEquals(16, read.size());
        assertEquals(4, plan.railCount());
        assertEquals(clear, plan.clearance());
        assertEquals(VanillaRailGeometry.Shape.ASCENDING_EAST, plan.segments().get(1).shape());
        for (var point : route) {
            for (int dy = -1; dy <= 2; dy++) {
                assertTrue(read.contains(at(point, dy)));
            }
        }
        route.clear();
        assertEquals(4, plan.segments().size());
        assertThrows(UnsupportedOperationException.class, () -> plan.segments().clear());
        assertThrows(UnsupportedOperationException.class, () -> plan.clearance().clear());
    }

    @Test
    void invalidGeometryAndCompleteFootprintRejectedBeforeReading() {
        ShelterSiteSearch.Reader unread = ignored -> { throw new AssertionError("Unexpected terrain read"); };
        for (var route : List.of(List.<BlockPoint>of(), List.of(START), List.of(START, START),
                List.of(START, new BlockPoint(2, 64, 0)))) {
            assertEquals(INVALID_GEOMETRY, VanillaRailSitePreparation.prepare(route, PLOT, EXCLUDED, unread)
                    .err().toOptional().orElseThrow());
        }
        // Every role is within the allowed plot and outside the exclusion.
        for (var point : FLAT) {
            for (int dy = -1; dy <= 2; dy++) {
                var cell = at(point, dy);
                assertEquals(OUTSIDE_CORRIDOR,
                        VanillaRailSitePreparation.prepare(FLAT, PLOT, new Cuboid(cell, cell), unread)
                                .err().toOptional().orElseThrow());
            }
        }
        for (var plot : List.of(
                new Cuboid(new BlockPoint(0, 64, 0), new BlockPoint(1, 66, 0)),
                new Cuboid(new BlockPoint(0, 63, 0), new BlockPoint(1, 65, 0)),
                new Cuboid(new BlockPoint(0, 63, 0), new BlockPoint(0, 66, 0)))) {
            assertEquals(OUTSIDE_CORRIDOR, VanillaRailSitePreparation.prepare(FLAT, plot, EXCLUDED, unread)
                    .err().toOptional().orElseThrow());
        }
        // A loop may return to the same horizontal column at another height.
        // The rails are distinct and geometrically legal, but clearance and support conflict.
        var stacked = List.of(START, NEXT, new BlockPoint(2, 65, 0), new BlockPoint(3, 65, 0),
                new BlockPoint(3, 65, 1), new BlockPoint(2, 65, 1), new BlockPoint(1, 65, 1),
                new BlockPoint(0, 65, 1), new BlockPoint(0, 65, 0));
        assertEquals(OVERLAPPING_CORRIDOR, VanillaRailSitePreparation.prepare(stacked, PLOT, EXCLUDED, unread)
                .err().toOptional().orElseThrow());
    }

    @Test
    void missingSupportUnknownAndObstructionsNeverPublishPartialWork() {
        var supports = List.of(at(START, -1), at(NEXT, -1));
        for (var target : supports) {
            for (var observation : ShelterSiteSearch.Observation.values()) {
                if (observation == SUPPORT) {
                    continue;
                }
                var result = VanillaRailSitePreparation.prepare(FLAT, PLOT, EXCLUDED,
                        cell -> cell.equals(target) ? observation : supports.contains(cell) ? SUPPORT : CLEARABLE);
                assertEquals(observation == UNAVAILABLE ? INCOMPLETE : SUPPORT_MISSING,
                        result.err().toOptional().orElseThrow());
            }
        }
        for (var point : FLAT) {
            for (int dy = 0; dy <= 2; dy++) {
                var target = at(point, dy);
                for (var observation : List.of(BLOCKED, SUPPORT, UNAVAILABLE)) {
                    var result = VanillaRailSitePreparation.prepare(FLAT, PLOT, EXCLUDED,
                            cell -> cell.equals(target) ? observation : supports.contains(cell) ? SUPPORT : CLEARABLE);
                    assertEquals(observation == UNAVAILABLE ? INCOMPLETE : VanillaRailSitePreparation.Failure.BLOCKED,
                            result.err().toOptional().orElseThrow());
                }
            }
        }
        var ready = VanillaRailSitePreparation.prepare(FLAT, PLOT, EXCLUDED,
                cell -> supports.contains(cell) ? SUPPORT : CLEAR).ok().toOptional().orElseThrow();
        assertEquals(2, ready.railCount());
        assertTrue(ready.clearance().isEmpty());
    }

    @Test
    void exactMaximumAndIntegerEdges() {
        var route = new ArrayList<BlockPoint>();
        for (int i = 0; i < VanillaRailGeometry.MAX_CELLS; i++) {
            route.add(new BlockPoint(i, 64, 0));
        }
        int[] reads = {0};
        var ready = VanillaRailSitePreparation.prepare(route, PLOT, EXCLUDED, cell -> {
            reads[0]++;
            return cell.y() == 63 ? SUPPORT : CLEARABLE;
        }).ok().toOptional().orElseThrow();
        assertEquals(256, VanillaRailSitePreparation.MAX_READS);
        assertEquals(VanillaRailSitePreparation.MAX_READS, reads[0]);
        assertEquals(64, ready.railCount());
        assertEquals(192, ready.clearance().size());
        var extreme = new Cuboid(new BlockPoint(Integer.MIN_VALUE, Integer.MIN_VALUE, 0),
                new BlockPoint(Integer.MAX_VALUE, Integer.MAX_VALUE, 0));
        for (int height : new int[]{Integer.MIN_VALUE, Integer.MAX_VALUE - 1, Integer.MAX_VALUE}) {
            var edge = List.of(new BlockPoint(Integer.MAX_VALUE - 1, height, 0),
                    new BlockPoint(Integer.MAX_VALUE, height, 0));
            assertEquals(OUTSIDE_CORRIDOR, VanillaRailSitePreparation.prepare(edge, extreme, EXCLUDED,
                    cell -> { throw new AssertionError(); }).err().toOptional().orElseThrow());
        }
        var edge = List.of(new BlockPoint(Integer.MIN_VALUE, Integer.MAX_VALUE - 2, 0),
                new BlockPoint(Integer.MIN_VALUE + 1, Integer.MAX_VALUE - 2, 0));
        assertEquals(2, VanillaRailSitePreparation.prepare(edge, extreme, EXCLUDED,
                cell -> cell.y() == Integer.MAX_VALUE - 3 ? SUPPORT : CLEAR)
                .ok().toOptional().orElseThrow().railCount());
    }

    @Test
    void nullContractsAndDefensiveCopies() {
        ShelterSiteSearch.Reader clear = ignored -> CLEAR;
        assertThrows(NullPointerException.class, () -> VanillaRailSitePreparation.prepare(null, PLOT, EXCLUDED, clear));
        assertThrows(NullPointerException.class, () -> VanillaRailSitePreparation.prepare(FLAT, null, EXCLUDED, clear));
        assertThrows(NullPointerException.class, () -> VanillaRailSitePreparation.prepare(FLAT, PLOT, null, clear));
        assertThrows(NullPointerException.class, () -> VanillaRailSitePreparation.prepare(FLAT, PLOT, EXCLUDED, null));
        assertThrows(NullPointerException.class, () -> VanillaRailSitePreparation.prepare(FLAT, PLOT, EXCLUDED,
                cell -> null));
        assertThrows(NullPointerException.class, () -> VanillaRailSitePreparation.prepare(FLAT, PLOT, EXCLUDED,
                cell -> cell.y() == 63 ? SUPPORT : null));
        var segments = new ArrayList<>(VanillaRailGeometry.plan(FLAT).ok().toOptional().orElseThrow());
        var clearance = new ArrayList<>(List.of(START));
        var proposal = new VanillaRailSitePreparation.Proposal(segments, clearance);
        segments.clear();
        clearance.clear();
        assertEquals(2, proposal.railCount());
        assertEquals(List.of(START), proposal.clearance());
    }
}
