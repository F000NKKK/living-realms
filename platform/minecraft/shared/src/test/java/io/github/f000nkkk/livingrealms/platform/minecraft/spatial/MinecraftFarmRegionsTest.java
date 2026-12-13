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

final class MinecraftFarmRegionsTest {
    private static final UUID OWNER = new UUID(0, 1);
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final BlockPoint MARKER = new BlockPoint(0, 64, 0);
    private static final Cuboid PLOT = new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(256, 80, 32));
    private static Settlement settlement(int id) {
        return new Settlement(new UUID(0, id + 2), OWNER, WORLD, PLOT, new Revision(1));
    }
    private static Cuboid area(int x) {
        return new Cuboid(new BlockPoint(x, 64, 4), new BlockPoint(x + 3, 64, 4));
    }

    @Test
    void fieldRoundTripAndClearKeepOnlyExplicitDesignations() {
        var registry = new MinecraftFarmRegions();
        var home = settlement(0);
        assertNull(registry.get(home.id()));
        assertTrue(registry.assign(home, MARKER, true, area(4)));
        assertTrue(registry.assign(home, MARKER, true, area(8)));
        var encoded = MinecraftFarmRegions.CODEC.encodeStart(JsonOps.INSTANCE, registry).getOrThrow().getAsJsonObject();
        var restored = MinecraftFarmRegions.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assertEquals(registry.get(home.id()), restored.get(home.id()));
        assertEquals(area(8), restored.get(home.id()).bounds());
        assertTrue(restored.get(home.id()).matches(home, MARKER));
        assertFalse(restored.get(home.id()).matches(home, new BlockPoint(1, 64, 0)));
        assertFalse(restored.get(home.id()).matches(new Settlement(home.id(), new UUID(1, 2), WORLD, PLOT, new Revision(2)), MARKER));
        assertFalse(restored.get(home.id()).matches(new Settlement(home.id(), OWNER, new NamespacedId("minecraft", "the_nether"), PLOT, new Revision(2)), MARKER));
        assertTrue(restored.clear(home.id()));
        assertFalse(restored.clear(home.id()));
        var empty = MinecraftFarmRegions.CODEC.encodeStart(JsonOps.INSTANCE, restored).getOrThrow();
        assertNull(MinecraftFarmRegions.CODEC.parse(JsonOps.INSTANCE, empty).getOrThrow().get(home.id()));
        var entries = encoded.getAsJsonArray("regions");
        entries.add(entries.get(0).deepCopy());
        assertTrue(MinecraftFarmRegions.CODEC.parse(JsonOps.INSTANCE, encoded).error().isPresent());
    }

    @Test
    void rejectsOverlapExcessVolumeAndCapacityWithoutDestroyingPreviousDesignation() {
        var registry = new MinecraftFarmRegions();
        var first = settlement(0);
        assertTrue(registry.assign(first, MARKER, true, area(4)));
        assertFalse(registry.assign(settlement(1), MARKER, false, area(5)));
        assertFalse(registry.assign(first, MARKER, true, PLOT));
        assertEquals(area(4), registry.get(first.id()).bounds());
        for (int i = 1; i < MinecraftFarmRegions.CAPACITY; i++) {
            assertTrue(registry.assign(settlement(i), MARKER, false, area(4 + i * 4)));
        }
        assertFalse(registry.assign(settlement(99), MARKER, false, area(200)));
        assertTrue(registry.assign(first, MARKER, true, area(200)));
        assertTrue(registry.clear(first.id()));
        assertTrue(registry.assign(settlement(99), MARKER, false, area(200)));
    }

    @Test
    void maintenanceRequiresOwnerFoundedFieldAndBoundStockAndPersistsUntilDisabled() {
        var registry = new MinecraftFarmRegions();
        var home = settlement(0);
        var policy = new MinecraftFarmRegions.Maintenance("carrot", new net.minecraft.core.BlockPos(2, 64, 4));
        var enabled = java.util.Optional.of(policy);
        assertFalse(registry.configure(home, MARKER, enabled));
        assertTrue(registry.assign(home, MARKER, true, area(4)));
        assertTrue(registry.get(home.id()).maintenance().isEmpty());
        assertFalse(registry.configure(home, new BlockPoint(1, 64, 0), enabled));
        assertFalse(registry.configure(home, MARKER, java.util.Optional.of(
                new MinecraftFarmRegions.Maintenance("unknown", policy.stock()))));
        assertFalse(registry.configure(home, MARKER, java.util.Optional.of(
                new MinecraftFarmRegions.Maintenance("carrot", new net.minecraft.core.BlockPos(20, 64, 4)))));
        assertTrue(registry.configure(home, MARKER, enabled));
        var encoded = MinecraftFarmRegions.CODEC.encodeStart(JsonOps.INSTANCE, registry).getOrThrow();
        var restored = MinecraftFarmRegions.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assertEquals(enabled, restored.get(home.id()).maintenance());
        assertTrue(restored.configure(home, MARKER, java.util.Optional.empty()));
        assertTrue(restored.get(home.id()).maintenance().isEmpty());
        assertTrue(restored.configure(home, MARKER, enabled));
        assertTrue(restored.assign(home, MARKER, true, area(8)));
        assertTrue(restored.get(home.id()).maintenance().isEmpty());
    }
}
