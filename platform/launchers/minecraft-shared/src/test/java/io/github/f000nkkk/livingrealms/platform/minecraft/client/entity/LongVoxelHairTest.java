package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

class LongVoxelHairTest {
    @Test
    void makesOneConnectedSolidWithoutIntrudingOnEyes() {
        var cells = LongVoxelHair.shape();
        var queue = new ArrayDeque<LongVoxelHair.Cell>();
        var seen = new HashSet<LongVoxelHair.Cell>();
        queue.add(cells.iterator().next());
        while (!queue.isEmpty()) {
            var c = queue.removeFirst();
            if (!seen.add(c)) continue;
            for (Direction face : Direction.values()) {
                var other = c.adjacent(face);
                if (cells.contains(other) && !seen.contains(other)) queue.add(other);
            }
        }
        assertEquals(cells, seen);
        assertFalse(cells.stream().anyMatch(LongVoxelHair::insideHead));
        assertFalse(cells.stream().anyMatch(c -> c.z() <= -5 && c.y() >= -5 && c.x() >= -3 && c.x() <= 2));
        assertTrue(cells.contains(new LongVoxelHair.Cell(2, 5, 5)), "distinct hanging rear tips");
        assertTrue(cells.stream().anyMatch(c -> cells.contains(c.adjacent(Direction.DOWN))
                && cells.contains(c.adjacent(Direction.EAST)) && cells.contains(c.adjacent(Direction.SOUTH))),
                "actual volume in every dimension");
    }

    @Test
    void coversBothTemplesWithoutSideBulgesAndSeparatesTheTwoTips() {
        var cells = LongVoxelHair.shape();
        for (int x : new int[]{-5, 4}) {
            for (int y = -8; y <= -6; y++) {
                assertTrue(cells.contains(new LongVoxelHair.Cell(x, y, -4)));
            }
            for (int y = -7; y <= -5; y++) {
                assertTrue(cells.contains(new LongVoxelHair.Cell(x, y, -3)));
                assertTrue(cells.contains(new LongVoxelHair.Cell(x, y, -2)));
            }
        }
        assertTrue(cells.stream().allMatch(c -> c.x() >= -5 && c.x() <= 4));
        assertEquals(8, cells.stream().filter(c -> c.z() == 6).count());
        for (int side : new int[]{-1, 1}) {
            var lock = cells.stream().filter(c -> LongVoxelHair.section(c) == side).toList();
            assertTrue(lock.size() >= 20);
            var anchors = lock.stream().filter(c -> c.y() == 1).toList();
            assertFalse(anchors.isEmpty());
            assertTrue(anchors.stream().allMatch(c -> cells.contains(c.adjacent(Direction.DOWN))
                    && LongVoxelHair.section(c.adjacent(Direction.DOWN)) == 0));
            assertFalse(LongVoxelHair.bakeSection(side, side * 2, 1, 5).getCubes().isEmpty());
        }
    }

    private record Face(LongVoxelHair.Cell cell, Direction normal) {}

    @Test
    void coalescesOnlyExposedFacesAndFitsThePalette() {
        var cells = LongVoxelHair.shape();
        var patches = LongVoxelHair.patches(cells);
        Set<Face> expected = new HashSet<>();
        for (var c : cells) for (var face : Direction.values()) {
            var neighbor = c.adjacent(face);
            if (!cells.contains(neighbor) && !LongVoxelHair.insideHead(neighbor)) {
                expected.add(new Face(c, face));
            }
        }
        Set<Face> actual = new HashSet<>();
        for (var p : patches) {
            assertTrue(2 * (p.w() + p.d()) <= 32 && p.h() + p.d() <= 24, p.toString());
            for (int x = p.x(); x < p.x() + p.w(); x++) {
                for (int y = p.y(); y < p.y() + p.h(); y++) {
                    for (int z = p.z(); z < p.z() + p.d(); z++) {
                        assertTrue(actual.add(new Face(new LongVoxelHair.Cell(x,y,z), p.face())),
                                "duplicate surface");
                    }
                }
            }
        }
        assertEquals(expected, actual);
        assertTrue(patches.size() < expected.size() / 2, "planar neighbors are merged once at bake");
        assertEquals(patches.size(), LongVoxelHair.bake().getCubes().size());
    }
}
