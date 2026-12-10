package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.f000nkkk.livingrealms.platform.render.CitizenKneeMotion;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.core.Direction;

/** The shared wide-player leg UV, split without changing its neutral exterior. */
final class JointedCitizenLegs {
    static final String SHIN = "living_realms_shin";
    static final String KNEE_INSET = "living_realms_knee_inset";
    private static final int UV_SIZE = 64;
    private static final float WIDTH = 4;
    private static final float PANTS_GROW = 0.25F;
    private static final Set<Direction> UPPER = Set.of(
            Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.DOWN);
    private static final Set<Direction> SIDES = Set.of(
            Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST);
    private static final Set<Direction> FOOT = Set.of(Direction.UP);

    private JointedCitizenLegs() {}

    static ModelPart bake(float grow, boolean jointed) {
        var mesh = PlayerModel.createMesh(new CubeDeformation(grow), false);
        var original = LayerDefinition.create(mesh, UV_SIZE, UV_SIZE).bakeRoot();
        if (!jointed) return original;
        Map<String, ModelPart> children = new LinkedHashMap<>();
        for (var entry : mesh.getRoot().getChildren()) {
            String name = entry.getKey();
            ModelPart child = original.getChild(name);
            children.put(name, switch (name) {
                case "left_leg" -> leg(child.getInitialPose(), grow, true);
                case "right_leg" -> leg(child.getInitialPose(), grow, false);
                default -> child;
            });
        }
        return new ModelPart(List.of(), children);
    }

    private static ModelPart leg(PartPose pose, float grow, boolean left) {
        List<ModelPart.Cube> thigh = new ArrayList<>(2);
        List<ModelPart.Cube> shin = new ArrayList<>(4);
        List<ModelPart.Cube> inset = new ArrayList<>(2);
        shell(thigh, shin, inset, left ? 16 : 0, left ? 48 : 16, grow);
        shell(thigh, shin, inset, 0, left ? 48 : 32, grow + PANTS_GROW);
        ModelPart lower = part(shin, Map.of(), PartPose.offset(0, CitizenKneeMotion.JOINT_Y, 0));
        ModelPart bridge = part(inset, Map.of(), PartPose.offset(0, CitizenKneeMotion.JOINT_Y, 0));
        bridge.visible = false;
        return part(thigh, Map.of(SHIN, lower, KNEE_INSET, bridge), pose);
    }

    private static void shell(List<ModelPart.Cube> thigh, List<ModelPart.Cube> shin, List<ModelPart.Cube> inset,
            int u, int v, float grow) {
        float halfGrow = CitizenKneeMotion.segmentGrow(grow);
        thigh.add(cube(u, v, -halfGrow, halfGrow, grow, UPPER));
        shin.add(cube(u, v + CitizenKneeMotion.JOINT_Y, halfGrow, halfGrow, grow, SIDES));
        // V changes only for the side rows; the sole retains the original UV cap.
        shin.add(cube(u, v, halfGrow, halfGrow, grow, FOOT));
        // At 12 degrees the edge pulls away by at most 0.53 model units.
        // Overlap by 0.75 on both ends; shrink both horizontal axes so the
        // inset never fights the neutral surface or alters the trouser UVs.
        float insetGrow = grow - 0.0625F;
        inset.add(new ModelPart.Cube(u, v + CitizenKneeMotion.JOINT_Y - 1, -WIDTH / 2, -1,
                -WIDTH / 2, WIDTH, 2, WIDTH, insetGrow, -0.25F, insetGrow, false, UV_SIZE, UV_SIZE, SIDES));
    }

    private static ModelPart.Cube cube(int u, int v, float y, float yGrow, float grow, Set<Direction> faces) {
        return new ModelPart.Cube(u, v, -WIDTH / 2, y, -WIDTH / 2, WIDTH, CitizenKneeMotion.JOINT_Y, WIDTH,
                grow, yGrow, grow, false, UV_SIZE, UV_SIZE, faces);
    }

    private static ModelPart part(List<ModelPart.Cube> cubes, Map<String, ModelPart> children, PartPose initial) {
        var part = new ModelPart(cubes, children);
        part.setInitialPose(initial);
        part.loadPose(initial);
        return part;
    }
}
