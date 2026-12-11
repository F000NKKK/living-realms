package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenAttention.*;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenAttentionTest {
    @Test
    void soundTurnsTowardTheSourceThenReturnsWithoutRecoil() {
        var packed = encode(500, false, 181, 100);
        assertNull(sample(0, 500, 0));
        assertNull(sample(packed, 499, 0));
        assertEquals(0, sample(packed, 500, 0).look());
        var pose = sample(packed, 505, .5F);
        assertEquals(-179, pose.yaw());
        assertEquals(90, pose.pitch());
        assertEquals(2, pose.relativeYaw(179));
        assertEquals(32, pose.relativePitch());
        assertEquals(-68, pose.relativeYaw(0));
        assertEquals(0, pose.recoil());
        assertFalse(hitActive(packed, 505));
        assertTrue(sample(packed, 521, 0).look() < .1F);
        assertNull(sample(packed, 522, 0));
    }

    @Test
    void hitIsQuickAndExpiresAcrossTheWireClockWrap() {
        long tick = 0xffffffffL;
        var packed = encode(tick, true, -12.5F, -24);
        assertTrue(hitActive(packed, tick));
        assertEquals(0, sample(packed, tick, 0).recoil());
        var pose = sample(packed, tick + 2, 0);
        assertTrue(pose.hit());
        assertEquals(-12.5F, pose.yaw());
        assertEquals(-24, pose.relativePitch());
        assertTrue(pose.recoil() > .9F);
        assertTrue(sample(packed, tick + 8, .2F).recoil() < .2F);
        assertFalse(hitActive(packed, tick + 10));
    }
}
