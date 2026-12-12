package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

import io.github.f000nkkk.livingrealms.platform.render.CitizenHairSilhouette;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.platform.minecraft.client.entity.LongVoxelHair.Cell;
import static org.junit.jupiter.api.Assertions.*;

final class VoxelCitizenHairTest {
    @Test
    void everyStyleHasConnectedDepthAndLeavesFaceClear() {
        Set<Set<Cell>> distinct = new HashSet<>();
        for (var style : CitizenHairSilhouette.values()) {
            var cells = VoxelCitizenHair.shape(style);
            assertTrue(distinct.add(cells), style.name());
            assertFalse(cells.stream().anyMatch(LongVoxelHair::insideHead), style.name());
            assertFalse(cells.stream().anyMatch(c -> c.z() <= -5 && c.y() >= -5
                    && c.x() >= -3 && c.x() <= 2), style.name());
            assertTrue(cells.stream().anyMatch(c -> cells.contains(c.adjacent(Direction.DOWN))
                    && cells.contains(c.adjacent(Direction.EAST)) && cells.contains(c.adjacent(Direction.SOUTH))),
                    style.name());
            var queue = new ArrayDeque<Cell>();
            var seen = new HashSet<Cell>();
            queue.add(cells.iterator().next());
            while (!queue.isEmpty()) {
                var c = queue.removeFirst();
                if (!seen.add(c)) continue;
                for (var direction : Direction.values()) {
                    var next = c.adjacent(direction);
                    if (cells.contains(next) && !seen.contains(next)) queue.add(next);
                }
            }
            assertEquals(cells, seen, style.name());
            var patches = LongVoxelHair.patches(cells);
            assertTrue(patches.size() < 140, style + ": " + patches.size());
            int expected = 0;
            for (var c : cells) for (var direction : Direction.values()) {
                var next = c.adjacent(direction);
                if (!cells.contains(next) && !LongVoxelHair.insideHead(next)) expected++;
            }
            assertEquals(expected, patches.stream().mapToInt(LongVoxelHair.Patch::area).sum(), style.name());
            assertEquals(patches.size(), LongVoxelHair.bakeShape(cells, 0, 0, 0).getCubes().size());
        }
    }

    @Test
    void joinsFrontHairlineToBothTemplesWithoutCoveringTheEyes() {
        for (var style : CitizenHairSilhouette.values()) {
            var cells = VoxelCitizenHair.shape(style);
            for (int x = -4; x <= 3; x++) {
                assertTrue(cells.contains(new Cell(x, -7, -5)), style + " front " + x);
            }
            for (int sideX : new int[]{-5, 4}) {
                int edgeX = sideX < 0 ? -4 : 3;
                for (int y = -9; y <= -7; y++) {
                    assertTrue(cells.contains(new Cell(sideX, y, -4)), style + " temple " + sideX);
                }
                assertTrue(cells.contains(new Cell(sideX, -7, -5)), style.name());
                assertTrue(cells.contains(new Cell(edgeX, -6, -5)), style.name());
                assertTrue(cells.contains(new Cell(edgeX, -7, 4)), style.name());
            }
            assertFalse(cells.stream().anyMatch(c -> c.z() <= -5 && c.y() >= -5
                    && c.x() >= -3 && c.x() <= 2), style.name());
        }
    }

    @Test
    void coversTheRearScalpContinuouslyWithoutChangingTheCutOrMovingLocks() {
        for (var style : CitizenHairSilhouette.values()) {
            var cells = VoxelCitizenHair.shape(style);
            for (int x = -4; x <= 3; x++) {
                boolean edge = x == -4 || x == 3;
                int nape = switch (style) {
                    case LONG -> -1;
                    case BOB -> edge ? -3 : -1;
                    case WOLFCUT -> -2;
                    default -> edge ? -5 : -4;
                };
                for (int y = -9; y <= nape; y++) {
                    var cell = new Cell(x, y, 4);
                    assertTrue(cells.contains(cell), style + " rear scalp gap at " + cell);
                    assertEquals(0, LongVoxelHair.section(cell), style + " moving rear scalp");
                }
            }
            if (style != CitizenHairSilhouette.LONG) {
                assertFalse(cells.contains(new Cell(-1, 1, 4)), style + " covers the neck");
            }
        }
    }

    @Test
    void closesBothObliqueRearSeamsWithoutWideningTemplesOrMovingTheNape() {
        for (var style : CitizenHairSilhouette.values()) {
            var cells = VoxelCitizenHair.shape(style);
            int edgeNape = switch (style) {
                case LONG -> -1;
                case BOB -> -3;
                case WOLFCUT -> -2;
                default -> -5;
            };
            for (int side : new int[]{-5, 4}) {
                int rearEdge = side < 0 ? -4 : 3;
                for (int y = -9; y <= edgeNape; y++) {
                    var corner = new Cell(side, y, 4);
                    assertTrue(cells.contains(corner), style + " rear corner " + corner);
                    assertTrue(cells.contains(new Cell(side, y, 3)), style + " side return " + corner);
                    assertTrue(cells.contains(new Cell(rearEdge, y, 4)), style + " inner join " + corner);
                    assertEquals(0, LongVoxelHair.section(corner));
                }
                assertFalse(cells.contains(new Cell(side < 0 ? -6 : 5, -8, 3)));
            }
        }
    }

    @Test
    void layeredModelRetainsOnlyTheCurrentStyle() {
        var head = JointedCitizenLimbs.bake(0, false, false, true, false).getChild("head");
        for (var active : CitizenHairSilhouette.values()) {
            VoxelCitizenHair.pose(head, active, LongHairMotion.Pose.REST);
            for (var style : CitizenHairSilhouette.values()) {
                assertEquals(style == active, head.getChild(style.name()).visible);
            }
            assertFalse(head.getChild(active.name()).isEmpty());
        }
    }
}
