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
                assertEquals(10, cubes.size());
                for (int shell=0; shell<2; shell++) {
                    int start = shell*5;
                    float grow = layerGrow + shell*0.25F;
                    for (int strip=1; strip<=4; strip++) {
                        for (var face : cubes.get(start+strip).polygons) {
                            for (var p : face.vertices()) {
                                float y = Math.max(0, Math.min(12, p.y()));
                                assertEquals(p.z()<0 ? -2-grow-build.frontOffset(y) : 2+grow, p.z(), 1e-6F);
                            }
                        }
                        if (strip<4) {
                            float seamY = strip*3;
                            assertEquals(frontSeam(cubes.get(start+strip),seamY),
                                    frontSeam(cubes.get(start+strip+1),seamY));
                        }
                    }
                }
            }
        }
    }

    private static List<ModelPart.Vertex> frontSeam(ModelPart.Cube strip, float y) {
        for (var face : strip.polygons) {
            if (face.normal().z() < -0.5F) {
                return java.util.Arrays.stream(face.vertices())
                        .filter(p -> p.y()==y)
                        .sorted(java.util.Comparator.comparingDouble(ModelPart.Vertex::x))
                        .toList();
            }
        }
        throw new AssertionError("Missing front face");
    }
}
