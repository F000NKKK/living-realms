package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.f000nkkk.livingrealms.platform.render.CitizenClothedBuild;
import net.minecraft.client.model.geom.ModelPart;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ClothedCitizenTorsoTest {
    @Test
    void allGarmentShellsKeepContinuousSeamsAndAnUnchangedRear() {
        for (float layerGrow : new float[]{0F, 0.07F, 0.23F, 0.28F}) {
            var torso = JointedCitizenLimbs.bake(layerGrow, false, false, false, true).getChild("body");
            assertTrue(torso.hasChild(ClothedCitizenTorso.ORIGINAL));
            for (var build : CitizenClothedBuild.values()) {
                if (build == CitizenClothedBuild.ORIGINAL) continue;
                var shape = torso.getChild(build.name());
                List<ModelPart.Cube> cubes = new ArrayList<>();
                shape.visit(new PoseStack(), (pose, path, i, cube) -> cubes.add(cube));
                assertEquals(200, cubes.size());
                for (int shell = 0; shell < 2; shell++) {
                    checkShell(cubes.subList(shell * 100, (shell + 1) * 100),
                            layerGrow + shell * 0.25F, 16 + shell * 16, build);
                }
            }
        }
    }

    private static void checkShell(List<ModelPart.Cube> cubes, float grow, int v, CitizenClothedBuild build) {
        float[] rows = {-grow, 0.75F, 1.5F, 2.25F, 3, 3.75F, 4.5F, 5.25F, 6, 7.5F, 9, 12 + grow};
        float[] cols = new float[9];
        for (int col = 0; col < cols.length; col++) {
            cols[col] = (4 + grow) * (col / 4F - 1);
        }
        for (int row = 0; row < rows.length - 1; row++) {
            int strip = 1 + row * cols.length;
            for (var side : cubes.get(strip).polygons) {
                for (var p : side.vertices()) {
                    if (p.z() > 0) assertEquals(2 + grow, p.z(), 1e-6F);
                }
            }
            for (int col = 0; col < cols.length - 1; col++) {
                int i = strip + col + 1;
                var face = cubes.get(i).polygons[0];
                assertTrue(face.normal().z() < -0.93F);
                assertEquals(1, face.normal().length(), 1e-6F);
                for (var p : face.vertices()) {
                    float y = Math.max(0, Math.min(12, p.y()));
                    float depth = -2 - grow - p.z();
                    float expected = build.frontOffset(y);
                    assertTrue(depth >= -1e-6F && depth <= expected + 1e-6F);
                    if (p.x() == 0) assertEquals(expected, depth, 1e-6F);
                    if (y == 0 || y == 9 || y == 12) assertEquals(0, depth, 1e-6F);
                    assertEquals((v + 4 + y) / 64, p.v(), 1e-6F);
                    assertTrue(p.x() == cols[col] || p.x() == cols[col + 1]);
                }
                if (col < cols.length - 2) {
                    float x = cols[col + 1];
                    assertEquals(edge(face, p -> p.x() == x),
                            edge(cubes.get(i + 1).polygons[0], p -> p.x() == x));
                }
                if (row < rows.length - 2) {
                    float y = rows[row + 1];
                    assertEquals(edge(face, p -> p.y() == y),
                            edge(cubes.get(i + cols.length).polygons[0], p -> p.y() == y));
                }
                if (col == 0 || col == cols.length - 2) {
                    float x = cols[col == 0 ? 0 : cols.length - 1];
                    var side = java.util.Arrays.stream(cubes.get(strip).polygons)
                            .filter(q -> Math.abs(q.normal().x()) > .99F
                                    && java.util.Arrays.stream(q.vertices()).allMatch(p -> p.x() == x))
                            .findFirst().orElseThrow();
                    assertEquals(positions(edge(face, p -> p.x() == x)),
                            positions(edge(side, p -> p.z() < 0)));
                }
            }
        }
        var edge = edge(cubes.get(29).polygons[0], p -> p.y() == 3);
        assertTrue(edge.get(1).z() < edge.get(0).z());
    }

    private static List<List<Float>> positions(List<ModelPart.Vertex> vertices) {
        return vertices.stream().map(p -> List.of(p.x(), p.y(), p.z())).toList();
    }

    private static List<ModelPart.Vertex> edge(ModelPart.Polygon face,
            java.util.function.Predicate<ModelPart.Vertex> onEdge) {
        var edge = java.util.Arrays.stream(face.vertices()).filter(onEdge)
                .sorted(java.util.Comparator.comparingDouble(ModelPart.Vertex::y)
                        .thenComparingDouble(ModelPart.Vertex::x))
                .toList();
        assertEquals(2, edge.size());
        return edge;
    }
}
