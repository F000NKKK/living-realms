package io.github.f000nkkk.livingrealms.platform.minecraft.item;

import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RealmScaffoldClaimTest {
    @Test
    void physicalClaimRoundTripsExactIdentityAndCopiesItsPosition() {
        var movable = new BlockPos.MutableBlockPos(31, -42, -17);
        var claim = new RealmScaffoldClaim.Installation(UUID.randomUUID(), UUID.randomUUID(), movable);
        movable.set(0, 0, 0);
        assertEquals(new BlockPos(31, -42, -17), claim.position());

        var tag = (CompoundTag) RealmScaffoldClaim.Installation.CODEC
                .encodeStart(NbtOps.INSTANCE, claim).result().orElseThrow();
        assertEquals(claim, RealmScaffoldClaim.Installation.CODEC.parse(NbtOps.INSTANCE, tag).result().orElseThrow());
        for (String required : new String[]{"order", "token", "position"}) {
            var broken = tag.copy();
            broken.remove(required);
            assertTrue(RealmScaffoldClaim.Installation.CODEC.parse(NbtOps.INSTANCE, broken).result().isEmpty());
        }
    }
}
