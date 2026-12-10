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
    private static final Set<Direction> SIDES = Set.of(
            Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST);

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

    private static void shell(List<ModelPart.Cube> cubes, int v, float grow, CitizenClothedBuild build) {
        cubes.add(new ModelPart.Cube(16, v, -4, 0, -2, 8, 12, 4,
                grow, grow, grow, false, UV, UV, CAPS));
        for (int y=0; y<12; y+=3) {
            var strip = new ModelPart.Cube(16, v+y, -4, y, -2, 8, 3, 4,
                    grow, 0, grow, false, UV, UV, SIDES);
            for (int i=0; i<strip.polygons.length; i++) {
                var old = strip.polygons[i];
                var vertices = old.vertices().clone();
                for (int j=0; j<vertices.length; j++) {
                    var p = vertices[j];
                    float py = p.y() == 0 ? -grow : p.y() == 12 ? 12 + grow : p.y();
                    float pz = p.z() < 0 ? p.z() - build.frontOffset(p.y()) : p.z();
                    vertices[j] = new ModelPart.Vertex(p.x(), py, pz, p.u(), p.v());
                }
                var a = point(vertices[0]);
                var n = point(vertices[1]).sub(a).cross(point(vertices[2]).sub(a)).normalize();
                if (n.dot(old.normal()) < 0) n.negate();
                strip.polygons[i] = new ModelPart.Polygon(vertices, n);
            }
            cubes.add(strip);
        }
    }

    private static Vector3f point(ModelPart.Vertex p) {
        return new Vector3f(p.x(), p.y(), p.z());
    }
}
