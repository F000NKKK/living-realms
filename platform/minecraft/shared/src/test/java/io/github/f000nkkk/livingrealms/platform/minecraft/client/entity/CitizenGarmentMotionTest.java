package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenGarmentMotionTest {
    @Test
    void respondsToWalkingAndJumpingAndSettlesAtRest() {
        var walking = new CitizenGarmentMotion();
        var jumping = new CitizenGarmentMotion();
        assertEquals(0, walking.sample(0, 0, 0, 0, 1));
        assertEquals(0, jumping.sample(0, 0, 0, 0, 1));
        float walk = walking.sample(1, .2, 0, 0, 1);
        float rise = jumping.sample(1, 0, .35, 0, 1);
        assertTrue(walk > 0 && rise > walk && rise <= .045F);
        assertEquals(rise / 2, jumping.sample(1, 0, .35, 0, .5F));
        assertTrue(jumping.sample(2, 0, 0, 0, 1) < rise);
        for (int i = 3; i < 50; i++) jumping.sample(i, 0, 0, 0, 1);
        assertEquals(0, jumping.sample(50, 0, 0, 0, 1));
        assertEquals(0, walking.sample(2, 40, 0, 0, 1));
    }
}
