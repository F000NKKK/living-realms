package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.UUID;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.TransportStockIdentity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtOps;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class MinecraftTransportConsentsTest {
    private static UUID id(int n) { return new UUID(0, n); }
    private static final Cuboid BOUNDS = new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(10, 70, 10));
    private static CitizenTransportOrders.Order order(int n, int units) {
        return new CitizenTransportOrders.Order(id(n), id(100), id(200), new NamespacedId("minecraft", "overworld"),
                new BlockPoint(1, 64, 1), new BlockPoint(5, 64, 5), new NamespacedId("minecraft", "wheat"),
                units, CitizenTransportOrders.Priority.NORMAL);
    }
    private static MinecraftTransportConsents.Consent consent(int n) {
        return new MinecraftTransportConsents.Consent(order(n, 5), id(300), BOUNDS, id(400), id(401));
    }

    @Test void exactConsentSurvivesCodecRoundTripWithoutAuthorizingModifiedOrder() {
        var consents = new MinecraftTransportConsents();
        var expected = consent(1);
        assertTrue(consents.add(expected));
        assertFalse(consents.add(expected));
        var tag = MinecraftTransportConsents.CODEC.encodeStart(NbtOps.INSTANCE, consents).result().orElseThrow();
        var restored = MinecraftTransportConsents.CODEC.parse(NbtOps.INSTANCE, tag).result().orElseThrow();
        var actual = restored.get(id(1));
        assertEquals(expected, actual);
        assertTrue(actual.matches(order(1, 5), id(300), BOUNDS));
        assertFalse(actual.matches(order(1, 6), id(300), BOUNDS));
        assertFalse(actual.matches(order(1, 5), id(301), BOUNDS));
        assertNull(restored.get(id(2)));
    }

    @Test void rejectsSharedStockIdentityAndPrunesOnlyBudgetedEntries() {
        var consents = new MinecraftTransportConsents();
        assertFalse(consents.add(new MinecraftTransportConsents.Consent(order(1, 5), id(300), BOUNDS, id(400), id(400))));
        assertTrue(consents.add(consent(1)));
        assertTrue(consents.add(consent(2)));
        assertTrue(consents.add(consent(3)));
        consents.prune(1, row -> false);
        assertNull(consents.get(id(1)));
        assertNotNull(consents.get(id(2)));
        consents.prune(1, row -> true);
        consents.prune(1, row -> false);
        assertNull(consents.get(id(3)));
        assertNotNull(consents.get(id(2)));
    }

    @Test void nativeStampRoundTripDoesNotMatchMovedCoordinates() {
        var stamp = new TransportStockIdentity.Stamp(id(9), new BlockPos(1, 64, 1), "minecraft:overworld");
        var tag = TransportStockIdentity.Stamp.CODEC.encodeStart(NbtOps.INSTANCE, stamp).result().orElseThrow();
        var loaded = TransportStockIdentity.Stamp.CODEC.parse(NbtOps.INSTANCE, tag).result().orElseThrow();
        assertEquals(stamp, loaded);
        assertTrue(loaded.at(new BlockPos(1, 64, 1)));
        assertFalse(loaded.at(new BlockPos(2, 64, 1)));
        assertTrue(loaded.matches(new BlockPos(1, 64, 1), "minecraft:overworld"));
        assertFalse(loaded.matches(new BlockPos(1, 64, 1), "minecraft:the_nether"));
    }
}
