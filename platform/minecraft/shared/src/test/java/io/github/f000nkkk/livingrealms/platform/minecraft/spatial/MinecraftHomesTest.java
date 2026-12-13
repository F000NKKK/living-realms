package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.UUID;

import com.mojang.serialization.JsonOps;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlan;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.Settlement;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftHomesTest {
    private static final UUID ID = new UUID(0, 1), OWNER = new UUID(0, 2);
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final BlockPoint MARKER = new BlockPoint(0, 64, 0);
    private static final Cuboid PLOT = new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(256, 80, 32));
    private static final Settlement HOME = new Settlement(ID, OWNER, WORLD, PLOT, new Revision(1));

    private static ShelterPlan plan(int x) {
        return ShelterPlan.create(new BlockPoint(x, 64, 4), 5, 5, 3, PLOT).ok().toOptional().orElseThrow();
    }

    @Test
    void completedHomesSurviveReloadWithoutDuplicateOrOverlappingClaims() {
        var registry = new MinecraftHomes();
        assertTrue(registry.recordCompleted(HOME, MARKER, plan(4)));
        assertFalse(registry.recordCompleted(HOME, MARKER, plan(4)));
        assertFalse(registry.recordCompleted(HOME, MARKER, plan(8)));
        assertTrue(registry.recordCompleted(HOME, MARKER, plan(9)));
        var homes = registry.current(HOME, MARKER);
        assertEquals(2, homes.size());
        assertEquals(plan(4).bounds(), homes.getFirst().bounds());
        assertEquals(new Cuboid(new BlockPoint(5, 65, 5), new BlockPoint(7, 65, 7)), homes.getFirst().bedLayer());
        assertThrows(UnsupportedOperationException.class, homes::clear);
        var encoded = MinecraftHomes.CODEC.encodeStart(JsonOps.INSTANCE, registry).getOrThrow().getAsJsonObject();
        var restored = MinecraftHomes.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assertEquals(homes, restored.current(HOME, MARKER));
        var entries = encoded.getAsJsonArray("homes");
        entries.add(entries.get(0).deepCopy());
        assertTrue(MinecraftHomes.CODEC.parse(JsonOps.INSTANCE, encoded).error().isPresent());
    }

    @Test
    void liveScopeAndRegistryCapacityAreBounded() {
        var registry = new MinecraftHomes();
        assertTrue(registry.recordCompleted(HOME, MARKER, plan(4)));
        assertTrue(registry.current(new Settlement(ID, OWNER, WORLD, PLOT, new Revision(2)), MARKER).size() == 1);
        assertTrue(registry.current(new Settlement(ID, new UUID(0, 3), WORLD, PLOT, new Revision(1)), MARKER).isEmpty());
        assertTrue(registry.current(HOME, new BlockPoint(1, 64, 0)).isEmpty());
        assertTrue(registry.current(new Settlement(ID, OWNER, new NamespacedId("minecraft", "the_nether"), PLOT,
                new Revision(1)), MARKER).isEmpty());
        assertTrue(registry.current(new Settlement(ID, OWNER, WORLD, new Cuboid(MARKER, new BlockPoint(5, 72, 5)),
                new Revision(2)), MARKER).isEmpty());
        for (int i = 1; i < MinecraftHomes.CAPACITY; i++) {
            assertTrue(registry.recordCompleted(HOME, MARKER, plan(4 + i * 6)));
        }
        assertFalse(registry.recordCompleted(HOME, MARKER, plan(4 + MinecraftHomes.CAPACITY * 6)));
        assertEquals(MinecraftHomes.CAPACITY, registry.current(HOME, MARKER).size());
    }
}
