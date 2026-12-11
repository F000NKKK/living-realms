package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenBodyShape;
import io.github.f000nkkk.livingrealms.platform.render.CitizenKneeMotion;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.core.Direction;

/** Segments the wide-player limbs without changing the UVs or neutral exterior. */
final class JointedCitizenLimbs {
    static final String LOWER = "living_realms_lower";
    static final String INSET = "living_realms_joint_inset";
    private static final float HALF_LENGTH = CitizenKneeMotion.JOINT_Y;
    private static final int UV_SIZE = 64;
    private static final float WIDTH = CitizenBodyShape.VANILLA_LIMB_WIDTH_PIXELS;
    private static final float CLOTHING_GROW = CitizenBodyShape.OUTER_LIMB_GROW_PIXELS;
    private static final Set<Direction> PROXIMAL = Set.of(
            Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.DOWN);
    private static final Set<Direction> SIDES = Set.of(
            Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST);
    private static final Set<Direction> DISTAL_CAP = Set.of(Direction.UP);

    private JointedCitizenLimbs() {}

    static ModelPart bake(float grow, boolean jointsInArms, boolean jointsInLegs) {
        return bake(grow, jointsInArms, jointsInLegs, false, false);
    }

    static ModelPart bake(float grow, boolean jointsInArms, boolean jointsInLegs, boolean extendedHair,
            boolean torsoContours) {
        var mesh = PlayerModel.createMesh(new CubeDeformation(grow), false);
        if (extendedHair) VoxelCitizenHair.attach(mesh.getRoot().getChild("head"));
        var original = LayerDefinition.create(mesh, UV_SIZE, UV_SIZE).bakeRoot();
        if (!jointsInArms && !jointsInLegs && !torsoContours) return original;
        Map<String, ModelPart> children = new LinkedHashMap<>();
        for (var entry : mesh.getRoot().getChildren()) {
            String name = entry.getKey();
            ModelPart child = original.getChild(name);
            children.put(name, switch (name) {
                case "left_leg" -> jointsInLegs ? limb(child.getInitialPose(), grow, LEFT_LEG) : child;
                case "right_leg" -> jointsInLegs ? limb(child.getInitialPose(), grow, RIGHT_LEG) : child;
                case "left_arm" -> jointsInArms ? limb(child.getInitialPose(), grow, LEFT_ARM) : child;
                case "right_arm" -> jointsInArms ? limb(child.getInitialPose(), grow, RIGHT_ARM) : child;
                case "body" -> torsoContours ? ClothedCitizenTorso.bake(child, grow) : child;
                default -> child;
            });
        }
        return new ModelPart(List.of(), children);
    }

    private record Limb(float x, float top, int baseU, int baseV, int outerU, int outerV) {}

    private static final Limb LEFT_LEG = new Limb(-2, 0, 16, 48, 0, 48);
    private static final Limb RIGHT_LEG = new Limb(-2, 0, 0, 16, 0, 32);
    private static final Limb LEFT_ARM = new Limb(-1, -2, 32, 48, 48, 48);
    private static final Limb RIGHT_ARM = new Limb(-3, -2, 40, 16, 40, 32);

    private static ModelPart limb(PartPose pose, float grow, Limb limb) {
        List<ModelPart.Cube> upper = new ArrayList<>(2);
        List<ModelPart.Cube> lower = new ArrayList<>(4);
        List<ModelPart.Cube> inset = new ArrayList<>(2);
        shell(upper, lower, inset, limb, limb.baseU(), limb.baseV(), grow);
        shell(upper, lower, inset, limb, limb.outerU(), limb.outerV(), grow + CLOTHING_GROW);
        // Keep the pivot at the centre of the limb, not at the arm's off-centre shoulder.
        float centreX = limb.x() + WIDTH / 2;
        var pivot = PartPose.offset(centreX, limb.top() + HALF_LENGTH, 0);
        ModelPart distal = part(lower, Map.of(), pivot);
        ModelPart bridge = part(inset, Map.of(), pivot);
        bridge.visible = false;
        return part(upper, Map.of(LOWER, distal, INSET, bridge), pose);
    }

    private static void shell(List<ModelPart.Cube> upper, List<ModelPart.Cube> lower, List<ModelPart.Cube> inset,
            Limb limb, int u, int v, float grow) {
        float halfGrow = CitizenKneeMotion.segmentGrow(grow);
        upper.add(cube(u, v, limb.x(), limb.top() - halfGrow, halfGrow, grow, PROXIMAL));
        lower.add(cube(u, v + (int) HALF_LENGTH, -WIDTH / 2, halfGrow, halfGrow, grow, SIDES));
        // Continue side rows after the joint; keep the original UV on the hand/sole cap.
        lower.add(cube(u, v, -WIDTH / 2, halfGrow, halfGrow, grow, DISTAL_CAP));
        // At the maximum supported bend, the outer edge opens by at most 0.53 model units.
        // Overlap by 0.75 each way; shrink both horizontal axes to avoid coincident faces.
        float insetGrow = grow - 0.0625F;
        inset.add(new ModelPart.Cube(u, v + (int) HALF_LENGTH - 1, -WIDTH / 2, -1,
                -WIDTH / 2, WIDTH, 2, WIDTH, insetGrow, -0.25F, insetGrow, false, UV_SIZE, UV_SIZE, SIDES));
    }

    private static ModelPart.Cube cube(int u, int v, float x, float y, float yGrow, float grow,
            Set<Direction> faces) {
        return new ModelPart.Cube(u, v, x, y, -WIDTH / 2, WIDTH, HALF_LENGTH, WIDTH,
                grow, yGrow, grow, false, UV_SIZE, UV_SIZE, faces);
    }

    private static ModelPart part(List<ModelPart.Cube> cubes, Map<String, ModelPart> children, PartPose initial) {
        var part = new ModelPart(cubes, children);
        part.setInitialPose(initial);
        part.loadPose(initial);
        return part;
    }
}
