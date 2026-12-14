package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.UUID;
import com.mojang.serialization.JsonOps;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.Settlement;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftSupplyRegionsTest {
    private static final UUID OWNER = new UUID(0, 1);
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final BlockPoint MARKER = new BlockPoint(0, 64, 0);
    private static final Cuboid PLOT = new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(256, 80, 32));
    private static Settlement settlement(int id) {
        return new Settlement(new UUID(0, id + 2), OWNER, WORLD, PLOT, new Revision(1));
    }
    private static Cuboid area(int x) {
        return new Cuboid(new BlockPoint(x, 64, 4), new BlockPoint(x + 1, 64, 4));
    }

    @Test
    void roundTripAndClearKeepOnlyExplicitDesignations() {
        var registry = new MinecraftSupplyRegions();
        var home = settlement(0);
        assertNull(registry.get(home.id()));
        assertTrue(registry.assign(home, MARKER, true, area(4)));
        assertTrue(registry.assign(home, MARKER, true, area(8)));
        var encoded = MinecraftSupplyRegions.CODEC.encodeStart(JsonOps.INSTANCE, registry).getOrThrow().getAsJsonObject();
        var restored = MinecraftSupplyRegions.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assertEquals(registry.get(home.id()), restored.get(home.id()));
        assertEquals(area(8), restored.get(home.id()).bounds());
        assertTrue(restored.get(home.id()).matches(home, MARKER));
        assertFalse(restored.get(home.id()).matches(home, new BlockPoint(1, 64, 0)));
        assertFalse(restored.get(home.id()).matches(new Settlement(home.id(), new UUID(1, 2), WORLD, PLOT, new Revision(2)), MARKER));
        assertFalse(restored.get(home.id()).matches(new Settlement(home.id(), OWNER, new NamespacedId("minecraft", "the_nether"), PLOT, new Revision(2)), MARKER));
        assertTrue(restored.clear(home.id()));
        assertFalse(restored.clear(home.id()));
        var empty = MinecraftSupplyRegions.CODEC.encodeStart(JsonOps.INSTANCE, restored).getOrThrow();
        assertNull(MinecraftSupplyRegions.CODEC.parse(JsonOps.INSTANCE, empty).getOrThrow().get(home.id()));
        var entries = encoded.getAsJsonArray("regions");
        entries.add(entries.get(0).deepCopy());
        assertTrue(MinecraftSupplyRegions.CODEC.parse(JsonOps.INSTANCE, encoded).error().isPresent());
    }

    @Test
    void rejectsOverlapExcessVolumeAndCapacityWithoutDestroyingPreviousDesignation() {
        var registry = new MinecraftSupplyRegions();
        var first = settlement(0);
        assertTrue(registry.assign(first, MARKER, true, area(4)));
        assertFalse(registry.assign(settlement(1), MARKER, false, area(5)));
        assertFalse(registry.assign(first, MARKER, true, PLOT));
        assertEquals(area(4), registry.get(first.id()).bounds());
        for (int i = 1; i < MinecraftSupplyRegions.CAPACITY; i++) {
            assertTrue(registry.assign(settlement(i), MARKER, false, area(4 + i * 4)));
        }
        assertFalse(registry.assign(settlement(99), MARKER, false, area(100)));
        assertTrue(registry.assign(first, MARKER, true, area(100)));
        assertTrue(registry.clear(first.id()));
        assertTrue(registry.assign(settlement(99), MARKER, false, area(100)));
    }

    @Test
    void bakeryPolicyPausesWhenFoodStockMovesOrLosesAuthorization() {
        var registry = new MinecraftSupplyRegions();
        var ledger = new MinecraftFoodRations();
        var home = settlement(0);
        var construction = new BlockPoint(4, 64, 4);
        var food = new BlockPoint(5, 64, 4);
        var bench = new net.minecraft.core.BlockPos(6, 64, 4);
        assertTrue(registry.assign(home, MARKER, true, area(4)));
        var initial = new MinecraftSupplyRegions.Bakery(new net.minecraft.core.BlockPos(4, 64, 4), bench, 32);
        assertTrue(registry.configureBakery(home, MARKER, java.util.Optional.of(initial)));
        assertTrue(initial.usesStock(ledger.productionStock(home, null, construction)));
        assertTrue(ledger.enable(home, food));
        var authorized = ledger.get(home.id());
        assertFalse(initial.usesStock(ledger.productionStock(home, authorized, construction)));
        var updated = new MinecraftSupplyRegions.Bakery(new net.minecraft.core.BlockPos(5, 64, 4), bench, 32);
        assertTrue(registry.configureBakery(home, MARKER, java.util.Optional.of(updated)));
        assertTrue(updated.usesStock(ledger.productionStock(home, authorized, null)));
        assertFalse(updated.usesStock(ledger.productionStock(home, null, construction)));
        var json = MinecraftSupplyRegions.CODEC.encodeStart(JsonOps.INSTANCE, registry).getOrThrow();
        var restored = MinecraftSupplyRegions.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        assertTrue(restored.get(home.id()).bakery().orElseThrow().usesStock(food));
        assertTrue(ledger.enable(home, construction));
        assertFalse(updated.usesStock(ledger.productionStock(home, authorized, construction)));
        assertFalse(updated.usesStock(ledger.productionStock(home, ledger.get(home.id()), construction)));
    }

    @Test
    void bakeryPolicyBindsRealSupplyAndDisablesOnRegionReplacement() {
        var registry = new MinecraftSupplyRegions();
        var home = settlement(0);
        var policy = new MinecraftSupplyRegions.Bakery(new net.minecraft.core.BlockPos(4, 64, 4),
                new net.minecraft.core.BlockPos(6, 64, 4), 32);
        var enabled = java.util.Optional.of(policy);
        assertFalse(registry.configureBakery(home, MARKER, enabled));
        assertTrue(registry.assign(home, MARKER, true, area(4)));
        assertTrue(registry.get(home.id()).bakery().isEmpty());
        assertFalse(registry.configureBakery(home, MARKER, java.util.Optional.of(
                new MinecraftSupplyRegions.Bakery(policy.stock(), policy.bench(), 17))));
        assertFalse(registry.configureBakery(home, MARKER, java.util.Optional.of(
                new MinecraftSupplyRegions.Bakery(policy.stock(), new net.minecraft.core.BlockPos(20, 64, 4), 32))));
        assertFalse(registry.configureBakery(home, MARKER, java.util.Optional.of(
                new MinecraftSupplyRegions.Bakery(new net.minecraft.core.BlockPos(7, 64, 4), policy.bench(), 32))));
        assertTrue(registry.configureBakery(home, MARKER, enabled));
        var json = MinecraftSupplyRegions.CODEC.encodeStart(JsonOps.INSTANCE, registry).getOrThrow();
        var restored = MinecraftSupplyRegions.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        assertEquals(enabled, restored.get(home.id()).bakery());
        assertTrue(restored.configureBakery(home, MARKER, java.util.Optional.empty()));
        assertTrue(restored.get(home.id()).bakery().isEmpty());
        assertTrue(restored.configureBakery(home, MARKER, enabled));
        assertTrue(restored.assign(home, MARKER, true, area(8)));
        assertTrue(restored.get(home.id()).bakery().isEmpty());
    }
}
