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
    void greetingAndReplyUseDifferentSmoothGesturesWithoutChangingAngles() {
        long tick = 0xffffffF8L;
        long greeting = encodeGreeting(tick, false, -179.5F, -24F);
        long reply = encodeGreeting(tick, true, 120F, 30F);
        assertTrue(greetingCue(greeting));
        assertTrue(greetingCue(reply));
        assertFalse(hitActive(greeting, tick + 10));
        assertFalse(hitActive(reply, tick + 10));
        assertNull(sample(greeting, tick - 1, 0));
        assertEquals(0F, sample(greeting, tick, 0).greetingArm());
        assertEquals(0F, sample(reply, tick + 5, 0).greetingNod());
        var wave = sample(greeting, tick + 10, .5F);
        assertEquals(-179.5F, wave.yaw());
        assertEquals(-24F, wave.pitch());
        assertEquals(1F, wave.greetingArm());
        assertEquals(0F, wave.greetingNod());
        assertEquals(0F, wave.recoil());
        var nod = sample(reply, tick + 12, 0);
        assertEquals(120F, nod.yaw());
        assertEquals(30F, nod.pitch());
        assertEquals(0F, nod.greetingArm());
        assertEquals(1F, nod.greetingNod());
        assertTrue(sample(greeting, tick + 18, 0).greetingArm() < 1F);
        assertEquals(0F, sample(greeting, tick + 22, 0).greetingArm());
        assertEquals(0F, sample(reply, tick + 24, 0).greetingNod());
        assertNull(sample(greeting, tick + 28, 0));
        assertNull(sample(reply, tick + 28, 0));
    }

    @Test
    void childrenMirrorTwoPlayPulsesWithoutChangingDirectionOrHitState() {
        long tick = 0xffffffF8L;
        long first = encodePlay(tick, false, 90F, -15F);
        long reply = encodePlay(tick, true, -90F, 15F);
        assertTrue(greetingCue(first));
        assertTrue(greetingCue(reply));
        assertFalse(hitActive(first, tick + 5));
        assertEquals(0F, sample(first, tick, 0).greetingArm());
        assertEquals(1F, sample(first, tick + 5, 0).greetingArm());
        assertEquals(0F, sample(reply, tick + 5, 0).greetingArm());
        assertEquals(1F, sample(reply, tick + 10, 0).greetingArm());
        assertEquals(0F, sample(first, tick + 12, 0).greetingArm());
        var second = sample(first, tick + 17, 0);
        assertEquals(1F, second.greetingArm());
        assertEquals(.5F, second.greetingNod());
        assertEquals(90F, second.yaw());
        assertEquals(-15F, second.pitch());
        assertEquals(0F, second.recoil());
        assertEquals(1F, sample(reply, tick + 22, 0).greetingArm());
        assertNull(sample(reply, tick + 28, 0));
    }

    @Test
    void ordinaryAttentionNeverProducesSocialGestures() {
        for (boolean hit : new boolean[]{true, false}) {
            long cue = encode(100, hit, 30F, -12F);
            assertFalse(greetingCue(cue));
            var pose = sample(cue, 107, .5F);
            assertEquals(0F, pose.greetingArm());
            assertEquals(0F, pose.greetingNod());
            assertEquals(hit, pose.hit());
        }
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
