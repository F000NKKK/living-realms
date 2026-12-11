package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.f000nkkk.livingrealms.platform.render.CitizenClothedBuild;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.core.Direction;
import org.joml.Vector3f;

/** Reusable baked contours for the torso surfaces; only one alternative is drawn. */
final class ClothedCitizenTorso {
    static final String ORIGINAL = "living_realms_original_torso";
    private static final int UV = 64;
    private static final float JACKET = 0.25F;
    private static final Set<Direction> CAPS = Set.of(Direction.UP, Direction.DOWN);
    private static final Set<Direction> SIDES = Set.of(Direction.SOUTH, Direction.EAST, Direction.WEST);
    private static final Set<Direction> FRONT = Set.of(Direction.NORTH);
    private static final float[] ROWS = {0, 0.75F, 1.5F, 2.25F, 3, 3.75F, 4.5F, 5.25F, 6, 7.5F, 9, 12};
    // A single, rounded garment front, not two separately shaped forms.
    private static final float[] ACROSS_DEPTH = {0.20F, 0.54F, 0.82F, 0.955F, 1, 0.955F, 0.82F, 0.54F, 0.20F};

    private ClothedCitizenTorso() {}

    static ModelPart bake(ModelPart body, float dilation) {
        var originalPose = body.getInitialPose();
        Map<String, ModelPart> children = new LinkedHashMap<>();
        body.setInitialPose(PartPose.ZERO);
        body.loadPose(PartPose.ZERO);
        children.put(ORIGINAL, body);
        for (var build : CitizenClothedBuild.values()) {
            if (build == CitizenClothedBuild.ORIGINAL) continue;
            List<ModelPart.Cube> cubes = new ArrayList<>();
            shell(cubes, 16, dilation, build);
            shell(cubes, 32, dilation + JACKET, build);
            var child = new ModelPart(cubes, Map.of());
            child.setInitialPose(PartPose.ZERO);
            child.visible = false;
            children.put(build.name(), child);
        }
        var wrapped = new ModelPart(List.of(), children);
        wrapped.setInitialPose(originalPose);
        wrapped.loadPose(originalPose);
        return wrapped;
    }

    static void applyDepth(ModelPart contour, float deflection) {
        // Keep the rear attachment centered on the neutral back plane.
        contour.zScale = 1 + deflection;
        contour.z = -2 * deflection;
    }

    private static void shell(List<ModelPart.Cube> cubes, int v, float grow, CitizenClothedBuild build) {
        cubes.add(new ModelPart.Cube(16, v, -4, 0, -2, 8, 12, 4,
                grow, grow, grow, false, UV, UV, CAPS));
        for (int row = 1; row < ROWS.length; row++) {
            float top = ROWS[row - 1];
            float height = ROWS[row] - top;
            var sides = strip(v, top, height, grow, SIDES);
            for (int i = 0; i < sides.polygons.length; i++) {
                var old = sides.polygons[i];
                var vertices = old.vertices().clone();
                for (int j = 0; j < vertices.length; j++) {
                    var p = vertices[j];
                    vertices[j] = vertex(p, p.x(), p.u(), top, grow, ACROSS_DEPTH[0], build);
                }
                sides.polygons[i] = polygon(old, vertices);
            }
            cubes.add(sides);

            for (int col = 1; col < ACROSS_DEPTH.length; col++) {
                // Inherit vanilla vertex order and derive sub-UVs from the actual atlas mapping.
                var front = strip(v, top, height, grow, FRONT);
                var old = front.polygons[0];
                var vertices = old.vertices().clone();
                float leftU = 0;
                float rightU = 0;
                for (var p : vertices) {
                    if (p.x() < 0) leftU = p.u();
                    else rightU = p.u();
                }
                for (int j = 0; j < vertices.length; j++) {
                    var p = vertices[j];
                    int column = p.x() < 0 ? col - 1 : col;
                    float t = (float) column / (ACROSS_DEPTH.length - 1);
                    float x = column == 0 || column == ACROSS_DEPTH.length - 1
                            ? p.x() : (4 + grow) * (2 * t - 1);
                    vertices[j] = vertex(p, x, leftU + (rightU - leftU) * t,
                            top, grow, ACROSS_DEPTH[column], build);
                }
                front.polygons[0] = polygon(old, vertices);
                cubes.add(front);
            }
        }
    }

    private static ModelPart.Cube strip(int v, float y, float height, float grow, Set<Direction> faces) {
        return new ModelPart.Cube(16, v, -4, y, -2, 8, height, 4,
                grow, 0, grow, false, UV, UV, faces);
    }

    private static ModelPart.Vertex vertex(ModelPart.Vertex p, float x, float u,
            float top, float grow, float depth, CitizenClothedBuild build) {
        float y = p.y() == 0 ? -grow : p.y() == 12 ? 12 + grow : p.y();
        float z = p.z() < 0 ? p.z() - depth * build.frontOffset(p.y()) : p.z();
        return new ModelPart.Vertex(x, y, z, u, p.v() + top / UV);
    }

    private static ModelPart.Polygon polygon(ModelPart.Polygon old, ModelPart.Vertex[] vertices) {
        // Sum the two triangle normals for quads whose four corners are slightly non-planar.
        var a = point(vertices[0]);
        var b = point(vertices[1]).sub(a);
        var c = point(vertices[2]).sub(a);
        var d = point(vertices[3]).sub(a);
        var normal = b.cross(c, new Vector3f()).add(c.cross(d)).normalize();
        if (normal.dot(old.normal()) < 0) normal.negate();
        return new ModelPart.Polygon(vertices, normal);
    }

    private static Vector3f point(ModelPart.Vertex p) {
        return new Vector3f(p.x(), p.y(), p.z());
    }
}
