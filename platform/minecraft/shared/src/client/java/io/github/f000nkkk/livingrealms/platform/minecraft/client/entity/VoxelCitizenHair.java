package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import io.github.f000nkkk.livingrealms.platform.render.CitizenHairSilhouette;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.PartDefinition;

import static io.github.f000nkkk.livingrealms.platform.minecraft.client.entity.LongVoxelHair.Cell;

/** Connected model-space volumes. The only texture is an opaque pigment palette. */
final class VoxelCitizenHair {
    private static final CitizenHairSilhouette[] STYLES = CitizenHairSilhouette.values();
    private static final Map<CitizenHairSilhouette, Set<Cell>> SHAPES = shapes();
    private static final String LEFT_LOCK = "left_lock";
    private static final String RIGHT_LOCK = "right_lock";
    private static final int LOCK_PIVOT_Z = 5;

    private VoxelCitizenHair() {}

    static Set<Cell> shape(CitizenHairSilhouette style) {
        return SHAPES.get(style);
    }

    private static Map<CitizenHairSilhouette, Set<Cell>> shapes() {
        var result = new EnumMap<CitizenHairSilhouette, Set<Cell>>(CitizenHairSilhouette.class);
        for (var style : STYLES) result.put(style, build(style));
        return Map.copyOf(result);
    }

    private static Set<Cell> build(CitizenHairSilhouette style) {
        if (style == CitizenHairSilhouette.LONG) return LongVoxelHair.shape();
        var cells = new HashSet<Cell>();
        // Fully cover the scalp without a transparent parting or inflated hat cube.
        box(cells, -4, -9, -4, 3, -9, 3);
        box(cells, -3, -9, 4, 2, -6, 4);
        for (int x : new int[]{-5, 4}) {
            box(cells, x, -9, -3, x, -7, 3);
            box(cells, x, -8, 1, x, -6, 3);
        }
        for (int x = -4; x <= 3; x++) {
            int tip = switch (style) {
                case SIDE_PART -> x <= -2 ? -8 : (x <= 1 ? -7 : -6);
                case PIXIE -> x < 0 ? -7 : (x <= 2 ? -6 : -8);
                case WOLFCUT -> x == -1 || x == 0 ? -8 : -7;
                case BOB -> x == -4 || x == 3 ? -6 : -8;
                default -> -8;
            };
            box(cells, x, -9, -5, x, tip, -5);
        }
        switch (style) {
            case CROP -> box(cells, -2, -10, -2, 1, -10, 0);
            case SIDE_PART -> {
                box(cells, -1, -10, -4, 2, -10, 1);
                box(cells, 1, -9, -6, 3, -8, -6);
            }
            case TOPKNOT -> {
                box(cells, -2, -10, 1, 1, -10, 3);
                box(cells, -1, -11, 2, 1, -11, 4);
                box(cells, 0, -12, 2, 0, -12, 3);
            }
            case WOLFCUT -> {
                box(cells, -2, -10, -3, 2, -10, 1);
                box(cells, -4, -7, 4, 3, -2, 4);
                box(cells, -3, -6, 5, 2, -2, 5);
                box(cells, -4, -4, 4, -2, 1, 5);
                box(cells, 1, -4, 4, 3, 0, 5);
                for (int x : new int[]{-5, 4}) box(cells, x, -6, 2, x, -2, 4);
            }
            case PIXIE -> {
                box(cells, -3, -10, -3, 0, -10, 0);
                box(cells, -3, -9, -6, -1, -9, -6);
                box(cells, 0, -8, -6, 1, -7, -6);
            }
            case BOB -> {
                box(cells, -3, -6, 4, 2, 0, 4);
                box(cells, -3, -6, 5, 2, -1, 5);
                for (int x : new int[]{-5, 4}) {
                    box(cells, x, -8, -4, x, -3, 4);
                    box(cells, x, -2, 0, x, 0, 4);
                    box(cells, x, -4, 2, x, -1, 5);
                }
            }
            case LONG -> throw new AssertionError(style);
        }
        LongVoxelHair.closeHairline(cells);
        // Match the nape to the cut rather than enlarging the whole hair mass.
        switch (style) {
            case BOB -> LongVoxelHair.coverRearScalp(cells, -3, -1);
            case WOLFCUT -> LongVoxelHair.coverRearScalp(cells, -2, -2);
            default -> LongVoxelHair.coverRearScalp(cells, -5, -4);
        }
        return Set.copyOf(cells);
    }

    private static void box(Set<Cell> cells, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) {
            cells.add(new Cell(x, y, z));
        }
    }

    static void attach(PartDefinition head) {
        for (var style : STYLES) {
            if (style != CitizenHairSilhouette.LONG) {
                head.addOrReplaceChild(style.name(), LongVoxelHair.bakeShape(shape(style), 0, 0, 0), PartPose.ZERO);
            }
        }
        var longHair = head.addOrReplaceChild(CitizenHairSilhouette.LONG.name(),
                LongVoxelHair.bakeSection(0, 0, 0, 0), PartPose.ZERO);
        for (int side : new int[]{-1, 1}) {
            int pivotX = side * 2;
            longHair.addOrReplaceChild(side < 0 ? LEFT_LOCK : RIGHT_LOCK,
                    LongVoxelHair.bakeSection(side, pivotX, 1, LOCK_PIVOT_Z),
                    PartPose.offset(pivotX, 1, LOCK_PIVOT_Z));
        }
    }

    static void pose(ModelPart head, CitizenHairSilhouette selected, LongHairMotion.Pose motion) {
        for (var style : STYLES) head.getChild(style.name()).visible = style == selected;
        if (selected == CitizenHairSilhouette.LONG) {
            var hair = head.getChild(selected.name());
            var left = hair.getChild(LEFT_LOCK);
            var right = hair.getChild(RIGHT_LOCK);
            left.xRot = motion.pitch() * 0.8F;
            right.xRot = motion.pitch();
            left.zRot = motion.roll() * 0.85F;
            right.zRot = motion.roll();
        }
    }
}
